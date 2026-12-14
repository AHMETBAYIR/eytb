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

import androidx.compose.runtime.compositionLocalOf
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
