/*
 * Kaynak: Flow (GPL-3.0), ui/components/layout/FlowPaneScaffold.kt
 * eytb'ye uyarlanmıştır: dosyanın asıl işi — **pencere sınıfından gezinme düzenine** giden
 * tek karar — duruyor; `PaneScaffoldDirective` ve `androidx.window.core.layout.WindowSizeClass`
 * alınmadı. Gerekçe ticket 34'ün aynısı: `:app`'e `androidx.window` ağacını yalnız bir eşik
 * sabiti için sokmuyoruz, ve eytb'de liste-detay çift paneli yok (yani `PaneScaffoldDirective`
 * ile kuracağımız bir bölme yok). `flowWindowDpSize()` ölçümü yerine çağıran kendi ölçtüğü
 * genişliği veriyor (`BoxWithConstraints.maxWidth`); kitabın menteşe (foldable) durumu da
 * böylece düşüyor, çünkü eytb'nin kararı **yalnız genişliğe** bakıyor (ticket 38).
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * **Alt çubuk mu, yan ray mı?** — tek yer (ticket 38).
 *
 * Karar **ölçülen genişliğe** göre verilir, `Configuration.orientation`'a göre değil: çoklu
 * pencerede yarım ekran bir telefon "yatay" sayılır ama genişliği dikey bir telefon kadardır;
 * katlanabilirde pencere genişliği açıya bağlı değil. Flow'un kendi kuralı
 * (`flowUsesNavigationRail()` = `(expanded && mediumHeight) || (landscape && !mediumHeight)`)
 * bu yüzden **kopyalanmadı**: o kural yönelime bakıyor ve eşik olarak 840 dp'yi alıyor, oysa
 * ticket 38'in kabulü "≥600 dp genişlikte ray, altında değil yanında".
 *
 * Eşik uydurulmadı: 600 dp = `WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND`, yani Flow'un
 * `isCompact` sınırı — ticket 34'ün sütun kuralının kullandığı **aynı** sayı
 * (`ui/flow/ui/components/FeedGridLayout.kt`). İki yerde ayrı ayrı yazılıp ayrışmasın diye
 * sabit burada duruyor ve ızgara da buradan okuyor.
 */
internal val WidthClassMediumLowerBound: Dp = 600.dp

/**
 * Geniş pencerede gezinme **yanda**, dar pencerede **altta**.
 *
 * Alt çubuk dikeyde ~80 dp yiyor (ızgaranın iki satırı, ticket 38); geniş bir pencerede o
 * 80 dp'nin yeri yok ve ray aynı beş hedefi dikey bir kolon olarak veriyor. Ray genişliği
 * içerikten çalınıyor ama yatayda genişlik bol: aynı ekranda daha çok kart görünüyor.
 */
internal fun usesNavigationRail(windowWidth: Dp): Boolean = windowWidth >= WidthClassMediumLowerBound

/**
 * **Ray içerikten çalıyor: karar hangi genişlikte verilir?** — ticket 54, tek yer.
 *
 * Ticket 38'de iki eşik ayrıştı: gezinme **pencere** genişliğine bakıyordu (600 dp), ızgara ise
 * kendi **içerik** genişliğine (o da 600 dp). Ray açılınca içerik 80 dp daralıyor, yani
 * `W ∈ [600, 680)` aralığında ray açık, ızgara tek sütun **ve marj 0** oluyordu: 80 dp ödendi,
 * karşılığında ne sütun ne kenar boşluğu geldi. Rayın gerçekten karşılık verdiği ilk genişlik
 * 680 dp'ydi, ticket 38'in yazdığı 600 değil (`docs/research/adaptive-tv.md` §2.2).
 *
 * **Karar: sınıf, marj ve sütun sayısı pencere genişliğinde verilir; rayın 80 dp'si yalnız
 * hücreyi daraltır.** Öteki seçenek — rayın maliyetini gezinme eşiğine eklemek (ray ilk kez
 * 680 dp'de) — 600 dp'de rayı **kapatıyordu**, oysa 600 dp tam olarak "ray + iki sütun"un
 * sığdığı yer: 600 − 80 − 8 = 512 dp içerik, iki 256 dp hücre, 16 dp marj.
 *
 * Cihazda hedeflenen tablo (`FeedGridLayoutTest`, ticket 54): 590 → 1 sütun · 600 → ray **açık**,
 * 2 sütun, 16 dp marj · 932 → 3 sütun (tavan). Bu yüzden ızgara pencereyi buradan okuyor,
 * kendi ölçtüğü genişliği kullanmıyor.
 */
internal data class ContentInsets(
    /** Pencerenin genişliği — gezinme **ve** ızgara kararı bu tek sayıdan. */
    val windowWidth: Dp,
    /** Ray açıksa içerikten çaldığı genişlik; kapalıyken 0. */
    val railWidth: Dp = 0.dp,
) {
    /** Pencere genişliği bilinmiyorsa (önizleme/test) ızgaranın kendi ölçtüğü sayıya düş. */
    fun windowWidthOr(measuredContentWidth: Dp): Dp =
        if (!windowWidth.value.isNaN()) windowWidth else measuredContentWidth
}

/**
 * [EytbScreenScaffold] bu değeri **bir kez** veriyor; altındaki her ızgara aynı pencereyi ve
 * aynı ray maliyetini görüyor. Varsayılan "bilinmiyor" — çerçeve dışında çizilen bir önizleme
 * eski davranışa (kendi ölçtüğü genişlik) düşer, çökmez.
 */
internal val LocalContentInsets = compositionLocalOf { ContentInsets(Dp.Unspecified) }

// ---------------------------------------------------------------- çift panel (ticket 58)

/**
 * **Çift panel eşikleri** — ticket 58, tek yer.
 *
 * Sayılar uydurulmadı, `docs/research/adaptive-tv.md` §2.3 tablosundan geliyor ve gerekçesi
 * **detay panelinin sütun sayısı**: Kanallar'ın detayı bir *ızgara*, iki sütun ancak
 * 240 dp panel + 2 × 272 dp hücre + oluk sığdığında çıkıyor ⇒ pencere ~900 dp. Listeler'in
 * detayı satır listesi, 490 dp'de rahat ⇒ 840 dp (Flow'un `expanded` alt sınırı, yani
 * projede zaten var olan sayı).
 *
 * Eşik **pencerenin** genişliği: ray açılınca içerik daralıyor ama karar tek sayıdan
 * verilmeli (ticket 54'ün dersi — `ContentInsets.windowWidth`).
 */
internal val ChannelsTwoPaneLowerBound: Dp = 900.dp

/** 840 dp = `WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND`; Listeler paneli **ve** okuma ölçüsü. */
internal val WidthClassExpandedLowerBound: Dp = 840.dp

/** Kanallar'ın sol kolonu (§2.3: 240 dp panel + iki sütun 544 dp + oluk ≈ 800 dp içerik). */
internal val ChannelListPaneWidth: Dp = 240.dp

/** Listeler'in sol kolonu: satır listesi için 240 dp dar (kapak + ad + menü), 320 dp rahat. */
internal val PlaylistListPaneWidth: Dp = 320.dp

/** Okuma ölçüsü: geniş ekranda satır uzunluğunun üst sınırı (§T5). */
internal val ReadingMeasureMax: Dp = 720.dp

/** Kanallar çift panel mi? (≥900 dp — §2.3) */
internal fun channelsTwoPane(windowWidth: Dp): Boolean = windowWidth >= ChannelsTwoPaneLowerBound

/** Listeler çift panel mi? (≥840 dp — §2.3) */
internal fun listsTwoPane(windowWidth: Dp): Boolean = windowWidth >= WidthClassExpandedLowerBound

/**
 * İçeriğin okuma ölçüsü — `null` **sınır yok** demek.
 *
 * Eşiğin altında (`≤840 dp`) hiçbir şey değişmiyor: [ReadingMeasure] o zaman **hiçbir**
 * sarmalayıcı çizmiyor, yani telefon düzeni kompozisyon ağacı bakımından aynı kalıyor.
 * Bilinmeyen genişlikte (`Dp.Unspecified`, önizleme) de sınır yok: NaN ile `widthIn` verilmez.
 */
internal fun readingMeasureMax(windowWidth: Dp): Dp? =
    if (!windowWidth.value.isNaN() && windowWidth > WidthClassExpandedLowerBound) ReadingMeasureMax else null

/**
 * Pencerenin genişliği — [EytbRoot] bir kez ölçüp buradan veriyor (ticket 58).
 *
 * Neden yukarıda ölçülüyor: çift panel kararı **ekranların üstünde** verilmek zorunda
 * (iki panel, iki ayrı `Screen` durağının gövdesi yan yana çiziliyor; `EytbScreenScaffold`
 * her ekranın *içinde*). Ölçüm tek yerde kalsın diye `EytbScreenScaffold` de bu değeri
 * okuyor, kendi `maxWidth`'ini değil — iki eşik ayrışmasın. Ölçülmemişse (önizleme, test)
 * her çağıran kendi ölçtüğü genişliğe düşer.
 */
internal val LocalWindowWidth = compositionLocalOf { Dp.Unspecified }

/** Ölçülen genişlik yoksa verilen sayıya düş — NaN karşılaştırması tek yerde. */
@Composable
internal fun windowWidthOr(measured: Dp): Dp {
    val provided = LocalWindowWidth.current
    return if (provided.value.isNaN()) measured else provided
}

/**
 * **Çift panelde sol panelin kaydırma çıpasının anahtarı** (ticket 58).
 *
 * Kaydırma durumu `ChildFlow`'da, yani ekran durağının **üstünde** kuruluyor: sağ panel
 * (detay) açılıp kapanınca sol panelin `LazyListState` örneği aynı kalıyor ve geri dönüşte
 * liste başa sarmıyor. Anahtar yalnız **sekmeyi** içeriyor — seçim (hangi kanal/liste açık)
 * içerseydi her detay açılışında yeni bir çıpa doğardı. Bu yüzden fonksiyon seçim almıyor:
 * imzası "seçim karara girmez" kuralının kendisi.
 */
internal fun paneScrollKey(tab: EytbTab): String = "pane:" + tab.name

/**
 * **İki panel** — liste solda sabit, detay sağda kalanı.
 *
 * `ListDetailPaneScaffold` alınmadı (§2.4: `androidx.window` yok). Bizim ihtiyacımız onun
 * jenerik hâli değil: iki sabit genişlik kuralı ve iki panel *farklı ekranların gövdeleri*.
 */
@Composable
internal fun TwoPaneLayout(
    startWidth: Dp,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.width(startWidth).fillMaxHeight()) { start() }
        // Ayırıcı `VerticalDivider` (M3 1.2+) yerine düz kutu: BOM sürümüne bağlanmıyoruz.
        Box(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
        )
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) { end() }
    }
}

/**
 * **Okuma ölçüsü** (ticket 58) — `≤720 dp`, ortalanmış.
 *
 * Eşiğin altında **hiçbir düğüm eklemiyor** ([readingMeasureMax] `null`): `Ebeveyn`, `Geçmiş`
 * ve `Listeler` gövdesi bu sarmalayıcının içine alındı, telefon düzeninde ağaç aynı kalıyor.
 * `fillMaxWidth` yerine `widthIn(max)`: form alanları da (metin kutuları, düğmeler) ölçüye
 * uyuyor, çünkü hepsi bu kutunun içinde. Ortalama **üst hizalı**: uzun listelerde içerik
 * yukarıdan başlamalı, dikey ortalama kaydırmayı bozar.
 */
@Composable
internal fun ReadingMeasure(content: @Composable () -> Unit) {
    val max = readingMeasureMax(LocalWindowWidth.current)
    if (max == null) {
        content()
    } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(modifier = Modifier.widthIn(max = max).fillMaxHeight()) { content() }
        }
    }
}
