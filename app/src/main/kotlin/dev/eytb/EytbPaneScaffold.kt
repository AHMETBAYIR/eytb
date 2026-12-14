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
