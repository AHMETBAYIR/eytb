/*
 * Kaynak: Flow (GPL-3.0),
 *   ui/screens/home/HomeFeedBody.kt:88-96, 108-121, 204-219 (gövde/efekt ayrımı, kaydırmanın
 *     efektte okunması, "yüklenmedi" ile "boş"un ayrı dalları),
 *   ui/screens/home/HomeUiStateNormalization.kt:6-24 (çizimden önce tekilleştirme),
 *   ui/components/shared/card/VideoCardState.kt:76-110 (ilerleme: itme, çekme değil).
 * eytb'ye uyarlanmıştır: paket, veri modeli (`VideoSummary`, `FeedSections`), özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.eytb.gate.FeedSections
import dev.eytb.gate.VideoSummary
import dev.eytb.gate.feedSections
import dev.eytb.gate.uploadedAtText
import dev.eytb.index.feed.FeedLanes
import dev.eytb.index.room.ChannelSweep
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import java.time.Instant

/*
 * ## Neden bu dosya var (denetim `feed-cards.md` #1-#3, #5, #15)
 *
 * Akışın durumu **kompozisyona** bağlıydı: `ChildFeed`'in `remember`'ları `Screen.Player`
 * açılınca kompozisyondan çıkıyor, dönüşte liste başa sarıyor ve **her kanal yeniden**
 * okunuyordu. Flow'da aynı durum `HomeViewModel` + ekranın üstünde duran ızgara state'inde
 * yaşıyor (`HomeFeedBody.kt:88-96` `LifecycleStartEffect` yalnız *görünürlük* bildiriyor,
 * veri yeniden çekilmiyor). Buradaki karşılık: durum **ekran geçişinin üstünde** yaşayan bir
 * [FeedSession] (bkz. `EytbRoot.ChildFeed`), kaydırma için [FeedScroll] çıpası.
 *
 * Kararlar **saf fonksiyon** olarak burada duruyor (`feedFrame`, `feedVideos`,
 * `shouldReloadFeed`, `freshnessSummary`), çünkü `:app`'in Compose tarafı emülatörsüz test
 * edilemiyor; karar edilebiliyor.
 */

/** Gövdenin durumu — dördü ayrı cümle kurar, hiçbiri diğerinin yerine geçmez. */
internal enum class FeedPhase {
    /** Henüz **denenmedi** (ilk kare). "Video yok" demek yalan olurdu. */
    Loading,

    /** Allowlist boş: çocuk modunda hiçbir şey görünmez. */
    NoChannels,

    /** Kanallar var, indeks boş: ilk tarama sürüyor. */
    Preparing,

    /** Denendi ve gerçekten boş (ya da tur hata verdi). */
    Empty,

    /** Çizilecek video var. */
    Content,
}

/**
 * Tazelik şeridinin **saatsiz** yarısı: sayılar ve "son güncelleme" damgası.
 *
 * Şerit metni saatle birlikte kuruluyor ([freshnessSummary]); saat burada **tutulmuyor**
 * çünkü tiki yalnız şerit okuyacak.
 */
internal data class FeedStrip(
    val channelCount: Int,
    val offline: Boolean,
    val lastUpdated: Instant?,
)

/**
 * Feed gövdesinin **tek** girdisi.
 *
 * `Instant` alanı **yok**, bilinçli: saat tiki (`now`) yalnız şeritte yaşıyor
 * (`FreshnessStrip`), yani 30 saniyelik tik gövdeyi geçersizleştiremiyor
 * (`feed-cards.md` #15). Bu, "tik hiçbir şeyi tazelemesin" demek değil — "tazeleme yalnız
 * yaş etiketinde olsun" demek.
 */
internal data class FeedFrame(
    val phase: FeedPhase,
    val sections: FeedSections,
    val strip: FeedStrip,
)

/**
 * Tek tur: ham durumdan gövdeye. **Saat yok** (yukarıdaki sözleşme).
 *
 * Sıra Flow'un `HomeFeedBody.kt:204-219` sırası: önce "yükleniyor", sonra "boş" — ve "boş"
 * iddiası **yalnız** denendikten sonra kuruluyor (`videos != null`). Bizde `null` "hiç
 * denenmedi" demek; onu boş saymak ilk karede "Gösterilecek video yok" yazdırıyordu
 * (`feed-cards.md` #1).
 */
internal fun feedFrame(
    videos: List<VideoSummary>?,
    channels: List<ChannelId>,
    lastVisit: Instant?,
    error: String?,
    indexedVideos: Int,
    offline: Boolean,
    lastUpdated: Instant?,
): FeedFrame {
    val unique = feedVideos(videos.orEmpty())
    val phase =
        when {
            // Kanal yok: bu **yerel bir gerçek**, yükleme beklemeden söylenebilir.
            channels.isEmpty() -> FeedPhase.NoChannels
            // İlk kare: yükleme daha başlamadı (efekt kompozisyondan **sonra** koşuyor).
            videos == null && error == null -> FeedPhase.Loading
            videos == null -> FeedPhase.Empty // denendi, hata var: boş demek doğru
            unique.isEmpty() && indexedVideos == 0 && error == null -> FeedPhase.Preparing
            unique.isEmpty() -> FeedPhase.Empty
            else -> FeedPhase.Content
        }
    return FeedFrame(
        phase = phase,
        sections = feedSections(unique, lastVisit),
        strip = FeedStrip(channelCount = channels.size, offline = offline, lastUpdated = lastUpdated),
    )
}

/**
 * Çizimden **önce** tekilleştirme (kopya: Flow `HomeUiStateNormalization.kt:6-24`).
 *
 * Neden gerekli: liste `key = { videoId }` ile çiziliyor; aynı kimlik iki kez gelirse
 * `LazyVerticalGrid` `IllegalArgumentException: Key … was already used` atar ve **bütün
 * feed** ölür (`feed-cards.md` #15). Kaynağa güvenmek bir gün sessiz bir çökme demek.
 *
 * Değişmeyen liste **aynı örnek** olarak döner (`===`): anahtarlar ve `remember`'lar boşa
 * çalışmasın — upstream'in aynı kontrolü.
 */
internal fun feedVideos(videos: List<VideoSummary>): List<VideoSummary> {
    if (videos.size < 2) return videos
    val seen = HashSet<String>(videos.size)
    val unique = ArrayList<VideoSummary>(videos.size)
    for (video in videos) {
        if (seen.add(video.videoId.value)) unique.add(video)
    }
    return if (unique.size == videos.size) videos else unique
}

/**
 * Şerit metni — saati **yalnız burası** okur.
 *
 * Biçim `feed-cards.md` #15 öncesiyle aynı: yaş `:gate`'in `uploadedAtText` merdiveninden
 * (kanal satırındaki "son video 2 gün önce" ile tek biçim).
 */
internal fun freshnessSummary(strip: FeedStrip, now: Instant): String =
    buildString {
        append("${strip.channelCount} kanal")
        if (strip.offline) append("${DOT}çevrimdışı")
        uploadedAtText(strip.lastUpdated, now)?.let { append("$DOT son güncelleme $it") }
    }

/**
 * Yükleme anahtarı: "hangi girdiler için yüklendi".
 *
 * Allowlist, "Yenile" sayacı ve indeks tarama sürümü — üçü de değişince liste **gerçekten**
 * değişebilir. Ekran değişimi (oynatıcıya git/dön) bu anahtarı değiştirmez.
 */
internal data class FeedLoadKey(
    val channels: List<ChannelId>,
    val refresh: Int,
    val sweepRevision: Int,
)

internal fun feedLoadKey(
    channels: List<ChannelId>,
    refresh: Int,
    sweepRevision: Int,
): FeedLoadKey = FeedLoadKey(channels = channels, refresh = refresh, sweepRevision = sweepRevision)

/**
 * **Tazeleme kararı** — anahtar aynıysa yükleme yok.
 *
 * Denetim `feed-cards.md` #2'nin düzeltmesi bu satırda: oynatıcıdan dönüş aynı anahtarı
 * verir, yani ne kanal turu ne de kaydırma sıfırlaması olur. `null` = hiç yüklenmedi.
 */
internal fun shouldReloadFeed(loaded: FeedLoadKey?, next: FeedLoadKey): Boolean = loaded != next

/**
 * **Kaydırma çıpası** — kompozisyonun dışında yaşar.
 *
 * `rememberLazyGridState` `ChildFeed` içinde kuruluyordu; `Screen.Player` açılınca
 * `ChildFeed` kompozisyondan çıkıyor, dönüşte ızgara 0'dan başlıyordu. Çıpa [FeedSession]
 * ile birlikte **ekran geçişinin üstünde**: geri dönüşte ızgara bu indeksten kuruluyor
 * (`rememberLazyGridState(initialFirstVisibleItemIndex = …)`), yani ilk kare doğru yerde.
 */
internal class FeedScroll {

    private var index: Int = 0
    private var offset: Int = 0

    /** Kaydırma oldu: çıpa güncellenir. Diske yazılmaz — oturum içi bir hatırlama. */
    fun onScrolled(firstVisibleItemIndex: Int, firstVisibleItemScrollOffset: Int) {
        index = firstVisibleItemIndex.coerceAtLeast(0)
        offset = firstVisibleItemScrollOffset.coerceAtLeast(0)
    }

    fun initialIndex(): Int = index

    fun initialOffset(): Int = offset
}

/**
 * Akışın **ekran geçişinin üstünde** yaşayan durumu (`EytbRoot.ChildFlow` kuruyor).
 *
 * Compose state: yükleme bitince gövde kendiliğinden çizilsin diye. Kaydırma çıpası ve
 * yükleme anahtarı **düz alan**: ikisi de yeniden çizim tetiklemiyor, karar veriyor.
 */
internal class FeedSession(private val lastVisit: Instant?) {

    /** **Son ziyaret** damgası (ticket 13): oturumda bir kez, bölümleme bundan türer. */
    val visitedAt: Instant? get() = lastVisit

    val scroll = FeedScroll()

    /** Son yüklenen anahtar; `null` = henüz yüklenmedi. */
    var loadedKey: FeedLoadKey? = null

    var lanes: FeedLanes? by mutableStateOf(null)
    var error: String? by mutableStateOf(null)
    var denyReason: DenyReason? by mutableStateOf(null)
    var loading: Boolean by mutableStateOf(false)
    var refresh: Int by mutableIntStateOf(0)
    var sweeps: List<ChannelSweep> by mutableStateOf(emptyList())
    var indexedVideos: Int by mutableIntStateOf(0)
}
