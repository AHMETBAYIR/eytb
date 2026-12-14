/*
 * Kaynak: Flow-Tube/Flow (GPL-3.0), ui/components/shared/card/VideoCardThumbnail.kt
 * eytb'ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.LocalThumbnailQuality
import dev.eytb.formatDuration
import dev.eytb.gate.ThumbnailTiers
import dev.eytb.ui.flow.ui.components.shared.MediaTextBadge
import dev.eytb.ui.flow.ui.components.shared.RemoteImage
import dev.eytb.ui.flow.ui.components.shared.ThumbnailWatchProgress

/*
 * Özellik çıkarımı: Flow'un `MediaThumbnail`'i Coil + `videoId` tabanlı YouTube kare
 * çözümleme + DeArrow arka planı + hatırlatma/yaklaşan rozetleri içeriyor. eytb'de görsel
 * yükleyici bağımlılığı yok (Coil eklenmedi): yükleme tek yerden, [RemoteImage] üzerinden
 * yapılır.
 *
 * Kalanlar birebir Flow'un yerleşimi: 16:9, köşe `MaterialTheme.shapes.large` (=16 dp),
 * sağ altta süre rozeti **6 dp** içeride (`MediaThumbnailDefaults.BadgePadding`), alt kenarda
 * 3 dp izleme ilerlemesi. Ölçü 8 dp'ydi: KDoc onu Flow'un ölçüsü sayıyordu, oysa kaynak
 * `MediaThumbnail.kt:31` 6 dp.
 *
 * Ticket 17'de iki ekleme: [cornerRadius] parametresi (ızgara kartında 12 dp) ve **thumbnail
 * kalitesi**. Kalite, adresi **kapıdan gelen** biçimde değiştirir (`ThumbnailTiers.urlFor`):
 * `videoId`'den yeni URL **kurulmaz** (ADR-0001) ve tanınmayan biçim aynen geçer.
 */

private val BadgePadding = 6.dp
private const val THUMBNAIL_ASPECT = 16f / 9f

/**
 * Rozetin yazacağı metin; **`null` = rozet çizilmez**.
 *
 * Süre bilinmiyorken (`0` / negatif — extractor videoyu çözemedi) eskiden `--:--`
 * yazılıyordu: yer tutucu, "süresi şu kadar" diye okunan bir sayının yerini alıyordu.
 * Flow `MediaThumbnail.kt:88-97` rozeti `durationSeconds > 0` koşuluna bağlıyor; LibreTube
 * bilinmeyen süreyi `CANLI` diye **etiketliyor**, sayı uydurmuyor. Canlı yayında ise süre
 * diye bir şey yok, o yüzden yerine `CANLI` yazılıyor.
 */
internal fun durationBadgeText(
    durationSeconds: Long,
    isLive: Boolean,
): String? =
    when {
        isLive -> LIVE_BADGE_TEXT
        durationSeconds > 0L -> formatDuration(durationSeconds)
        else -> null
    }

/**
 * Canlı yayın rozeti — **tek metin**, tek yerde. Kart, oynatıcı ve kanal sekmesi aynı
 * kelimeyi yazıyor; üç ayrı yazım ("CANLI", "Canlı", "LIVE") aynı durumu üç farklı şey
 * gibi gösterirdi.
 */
internal const val LIVE_BADGE_TEXT = "CANLI"

/**
 * A card's thumbnail: the 16:9 still, the duration badge and the watch-progress bar.
 *
 * The image is **decorative**: it carries no `contentDescription` (parity #18, `feed-cards.md`
 * #4). Künyeyi kart satırı `cardSemantics` ile **bir kez** yayınlar; görsel de o metni
 * tekrarlasaydı aynı bilgi iki kez okunurdu.
 *
 * [width] `null` = kart gibi tam genişlik (feed, kanal sayfası). Sabit genişlik, **liste
 * satırı**nın 152 dp'lik küçük görseli için: aynı çizim iki yerde ayrı yazılmasın diye
 * parametre eklendi (Flow'un `width: Dp` parametresinin eytb'deki karşılığı — kaynakta
 * zorunluydu, burada varsayılanı tam genişlik).
 *
 * [cornerRadius]: Flow'da `stackedThumbnailShape(dense, fullBleed)` bir `Shape` döndürüyor
 * (`shapes.large` 16 dp / yoğun kartta `shapes.medium` 12 dp). Burada aynı iki sayı bir `Dp`
 * olarak taşınıyor: kopya dosyada `Shape` parametresi, çağrı yerlerinde `MaterialTheme`
 * okuması gerektirirdi.
 */
@Composable
internal fun VideoCardThumbnail(
    thumbnailUrl: String?,
    durationSeconds: Long,
    watchProgress: Float?,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    cornerRadius: Dp = 16.dp,
    /**
     * **Canlı yayın** (ticket 37): süre rozetinin yerine `CANLI` yazılır.
     *
     * Neden süre yazılmıyor: canlı yayında süre diye bir şey yok — extractor `-1` ya da `0`
     * döndürüyor, ikisini de "0:00" diye çizmek yalan olurdu (GLOSSARY: canlı yayında
     * süre yerine `CANLI` rozeti).
     */
    isLive: Boolean = false,
) {
    val shape = RoundedCornerShape(cornerRadius)
    // Kalite **burada** uygulanıyor: kart thumbnail'ı çizen tek yer burası (`MediaRow`,
    // geçmiş satırı, kanal sayfası hepsi buradan geçiyor). Kanal avatarları başka bir
    // bileşende ve `ytimg.com` host'unda olmadığı için eşleme onlara dokunmuyor.
    //
    // **İki adres, sırayla** (Flow `thumbnailNames`): istenen boyut her videoda üretilmiyor
    // (cihazda ölçüldü: 2005 tarihli bir videoda `hq720`/`sddefault` 404, `hqdefault` 200).
    // İlk adres düşerse `RemoteImage`'ın `onError`'ü bir sonrakine geçiriyor; böylece
    // "yüksek kalite" eski videoyu **boş** bırakmıyor, en az `hqdefault`'a düşüyor.
    val quality = LocalThumbnailQuality.current
    val candidates = remember(thumbnailUrl, quality) { ThumbnailTiers.urlCandidates(thumbnailUrl, quality) }
    var attempt by remember(candidates) { androidx.compose.runtime.mutableIntStateOf(0) }
    Box(
        modifier =
            modifier
                .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
                .aspectRatio(THUMBNAIL_ASPECT)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        RemoteImage(
            url = candidates.getOrNull(attempt),
            // Dekoratif: künye satırdan geliyor (parity #18).
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            onError = { if (attempt + 1 < candidates.size) attempt++ },
        )

        durationBadgeText(durationSeconds, isLive)?.let { badge ->
            MediaTextBadge(
                text = badge,
                modifier = Modifier.padding(BadgePadding).align(Alignment.BottomEnd),
            )
        }

        ThumbnailWatchProgress(
            progress = watchProgress,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
