/*
 * Kaynak: Flow (GPL-3.0), ui/components/FeedGridLayout.kt
 * eytb'ye uyarlanmıştır: `androidx.window.core.layout.WindowSizeClass` yerine aynı iki eşik
 * sabit olarak gömüldü (600 dp / 840 dp; 600 dp ticket 38'den beri ortak sabit
 * `dev.eytb.WidthClassMediumLowerBound`), sütun tercihi eytb'nin `FeedLayout`'una bağlandı,
 * kart stili (`VideoCardStyle`, `LocalVideoCardPreferences`), `cardsBleed`/`thumbnailsBleed`,
 * `rowWidth` ve `listContentPadding` çıkarıldı — eytb'de kart stili tercihi, tam genişlik
 * taşan liste ve ızgarayla hizalanması gereken ayrı satır yok.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.FeedLayout
import dev.eytb.WidthClassMediumLowerBound
import dev.eytb.ui.flow.ui.components.shared.card.VideoCardDefaults

/*
 * Sütun kuralı — **tek** yer, tüm video ızgaraları için (ticket 34).
 *
 * Karar **ölçülen genişliğe** göre verilir, `Configuration.orientation`'a göre değil: çoklu
 * pencerede yarım ekran bir telefon "yatay" sayılır ama genişliği dikey bir telefon kadardır,
 * katlanabilir cihazda da pencere genişliği açıya bağlı değil. Bu yüzden çağıran, **pencere**
 * genişliğini veriyor (ticket 54): ızgaranın kendi ölçtüğü genişlik ray açıkken 80 dp dardır, o
 * sayıyla karar vermek iki eşiği ayrıştırıyordu (`docs/research/adaptive-tv.md` §2.2). Rayın
 * maliyeti ayrı geliyor (`railWidth`) ve yalnızca hücreyi daraltır.
 *
 * Sayılar Flow'dan: 272 dp hücre alt sınırı, 460 dp üst sınır, otomatik sütun tavanı 3 ve
 * Flow'un `WindowSizeClass`'tan okuduğu iki eşik (600 = medium alt sınırı, 840 = large alt
 * sınırı). Yeni eşik uydurulmadı (ADR-0005).
 */

/** Flow'un `FeedCardMinWidth`'i: bir sütun düşmeden önceki en dar hücre (260 dp kart + oluk). */
internal val FeedCardMinWidth: Dp = 272.dp

/** Flow'un `FeedCardMaxWidth`'i: tavanlı bir hücre ne kadar büyürse geniş ekran yine sütun ekler. */
private val FeedCardMaxWidth: Dp = 460.dp

/**
 * `androidx.window.core.layout.WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND`.
 *
 * Sayı **Flow'dan**; sınıfın kendisi alınmadı, çünkü `androidx.window` ağacını yalnız iki
 * `Int` sabiti için `:app`'e sokmak istemedik (ticket 34). Altındaki her genişlik Flow'un
 * `isCompact` dalı: tek sütun, yani mevcut liste.
 *
 * Sabitin kendisi artık `dev.eytb.WidthClassMediumLowerBound` (ticket 38): gezinme rayı da
 * tam bu eşikte devreye girdiği için "600" tek yerde duruyor.
 */

/** `WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND` — Flow'un `LargeWindowSpacing` dalı. */
private val LargeWidthBound: Dp = 840.dp

/**
 * Flow'un `FEED_MAX_AUTO_COLUMNS`'ı: üçten fazla 16:9 thumbnail yan yana pul şeridi gibi
 * okunuyor, YouTube'un tablet düzeni de orada duruyor.
 */
private const val FEED_MAX_AUTO_COLUMNS = 3

/** Flow'un `Dimensions.ItemSpacing`'i. */
private val ItemSpacing: Dp = 12.dp

/** Izgaranın kendi yan boşluğu ve satır aralığı — Flow'un üç `*WindowSpacing` sabiti. */
private class FeedGridSpacing(
    val margin: Dp,
    val rowSpacing: Dp,
)

private val CompactWindowSpacing = FeedGridSpacing(margin = 0.dp, rowSpacing = ItemSpacing)
private val WideWindowSpacing = FeedGridSpacing(margin = 16.dp, rowSpacing = ItemSpacing)
private val LargeWindowSpacing = FeedGridSpacing(margin = 24.dp, rowSpacing = 16.dp)

/**
 * Sütun tercihinin eytb'deki karşılığı (Flow'da `HomeFeedColumns.AUTO` / `Fixed(n)`).
 *
 * - `LIST` → `null`, yani **otomatik**: dikeyde tek sütun, yatayda sığdığı kadar (2–3). Ürün
 *   sahibinin "yatayda ızgara" isteği (ticket 34) varsayılan seçenekte teslim edilsin diye
 *   otomatik dal **liste** tercihine bağlı: ebeveyn hiçbir şey yapmadan yatayda ızgarayı görür.
 * - `GRID` → sabit **iki** sütun (ticket 17'nin cihazda doğrulanmış davranışı, her genişlikte
 *   aynı). Kullanıcı tercihi varsa sabit sütun — Flow'un `columnPreference.fixedCount` dalı.
 */
private val FeedLayout.fixedColumns: Int?
    get() =
        when (this) {
            FeedLayout.LIST -> null
            FeedLayout.GRID -> 2
        }

/**
 * Her dikey video ızgarasının arkasındaki tek düzen kararı, böylece her ekran kartları aynı
 * biçimde ölçekliyor.
 *
 * Dar (compact) pencere tek sütun; daha geniş pencereler en az [FeedCardMinWidth] olacak kadar
 * hücreyle doluyor, `maxAutoColumns` ile tavanlanıyor ve bir hücre [FeedCardMaxWidth]'i geçecekse
 * yine sütun ekliyor.
 *
 * Hücreler yan yana yapışık; her kart **kendi** iç boşluğuyla ([FeedGridLayout.cardInset]) geri
 * çekiliyor. Bu yüzden ızgara, pencere marjından o iç boşluğu çıkarıp veriyor: thumbnail'lar
 * 16/24 dp marja oturuyor, iki kartın iç boşluğu aralarındaki oluğu yapıyor.
 */
internal data class FeedGridLayout(
    val cells: GridCells,
    val columns: Int,
    /** Izgaranın kendi yan boşluğu; kartın iç boşluğu thumbnail'ı marja getiriyor. */
    val contentPadding: Dp,
    /** Kart satırları arası dikey boşluk. */
    val rowSpacing: Dp,
    val isCompact: Boolean,
    /** Bu ızgaranın bir hücresinin genişliği, iç boşluk dahil. */
    val cardWidth: Dp,
    /**
     * Yoğun kart mı? Flow bunu "kullanıcı dar pencerede 3+ sütun istedi" diye hesaplıyor
     * (`DENSE_MIN_COLUMNS`); eytb'de sabit sütun tercihi en fazla 2 olduğu için o dal hiç
     * çalışmazdı. Burada karar **hücre genişliğinden**: hücre otomatik alt sınırın
     * ([FeedCardMinWidth]) altındaysa Flow'un yoğun kartı çizilir (`dense`), üstündeyse normal
     * kart. Böylece iki sütunlu liste tercihi (210 dp hücre) ticket 17'deki görünümünü koruyor,
     * yataydaki 2–3 sütun ise tam boy kartla çiziliyor.
     */
    val dense: Boolean = false,
    /** Her kartın hücresinden kendini geri çektiği miktar. */
    val cardInset: Dp = VideoCardDefaults.Inset,
)

/**
 * [columnPreference] kullanıcının ayarlarda seçtiği sütun sayısını sabitler; [maxAutoColumns]
 * yalnız otomatik türetmeyi tavanlar. [minCellWidth], sütun düşmeden önceki en dar hücre.
 *
 * [maxWidth] **pencere** genişliğidir (ticket 54): marj, sınıf ve sütun sayısı hep bu sayıdan
 * çıkar — gezinme rayı da aynı sayıyla karar veriyor, yani iki eşik artık tek ölçü. [railWidth]
 * ray açıkken içerikten çalınan genişliktir; sütun sayısını **değiştirmez**, yalnız çizim modunu
 * ve hücre aritmetiğini belirler.
 */
internal fun feedGridLayoutFor(
    maxWidth: Dp,
    columnPreference: FeedLayout = FeedLayout.LIST,
    maxAutoColumns: Int = FEED_MAX_AUTO_COLUMNS,
    minCellWidth: Dp = FeedCardMinWidth,
    railWidth: Dp = 0.dp,
): FeedGridLayout {
    val isCompact = maxWidth < WidthClassMediumLowerBound
    val spacing =
        when {
            maxWidth >= LargeWidthBound -> LargeWindowSpacing
            isCompact -> CompactWindowSpacing
            else -> WideWindowSpacing
        }
    val contentPadding = (spacing.margin - VideoCardDefaults.Inset).coerceAtLeast(0.dp)
    val availableWidth = (maxWidth - contentPadding * 2).coerceAtLeast(0.dp)
    val autoColumns = if (isCompact) 1 else adaptiveColumnsFor(availableWidth, minCellWidth)
    val automaticColumns = cappedColumns(availableWidth, autoColumns, maxAutoColumns)
    val columns = columnPreference.fixedColumns ?: automaticColumns
    // `Adaptive` yalnızca ızgaranın ölçtüğü genişlik ile kararın dayanağı **aynı** sayıyken
    // doğrudur. Ray açıkken ızgara 80 dp dar bir alanda ölçer, `Adaptive` sütunu oradan yeniden
    // türetir ve 600 dp'de verilen 2 sütun kararını 1'e geri alırdı — ticket 54'ün ta kendisi.
    // Sütun sayısı burada kesinleştiği için ızgara `Fixed` çiziyor.
    val cells =
        if (railWidth > 0.dp ||
            columnPreference.fixedColumns != null ||
            isCompact ||
            columns < autoColumns
        ) {
            GridCells.Fixed(columns)
        } else {
            GridCells.Adaptive(minCellWidth)
        }
    // Hücre genişliği **pencere** aritmetiğinden: rayın 80 dp'si hücreyi fiziksel olarak daraltır
    // (600 dp'de 296 değil 256 dp) ama sınıfı ve kartın iç boşluğunu değiştirmez — marj 16 dp
    // kalır, hücre daraldığı için iki sütun "yoğun" sayılmaz.
    val cardWidth = availableWidth / columns
    val dense = cardWidth < minCellWidth
    return FeedGridLayout(
        cells = cells,
        columns = columns,
        contentPadding = contentPadding,
        // Tek sütunda satır aralığı **yok**: liste kartı kendi 8 dp dikey ritmini taşıyor
        // (`VideoCardDefaults.RowVerticalPadding`), üstüne ızgara aralığı koymak dikey feed'i
        // bugünkü listeden daha seyrek gösterirdi.
        rowSpacing = if (columns > 1) spacing.rowSpacing else 0.dp,
        isCompact = isCompact,
        cardWidth = cardWidth,
        dense = dense,
        cardInset = if (dense) VideoCardDefaults.DenseInset else VideoCardDefaults.Inset,
    )
}

/** [GridCells.Adaptive]'in [minCellWidth] için türettiği sütun sayısı: sığan tam hücreler. */
private fun adaptiveColumnsFor(
    availableWidth: Dp,
    minCellWidth: Dp,
): Int = (availableWidth / minCellWidth).toInt().coerceAtLeast(1)

private fun cappedColumns(
    availableWidth: Dp,
    autoColumns: Int,
    maxAutoColumns: Int,
): Int {
    var columns = autoColumns.coerceAtMost(maxAutoColumns.coerceAtLeast(1))
    while (columns < autoColumns && availableWidth / columns > FeedCardMaxWidth) columns++
    return columns
}

/**
 * Izgaranın **ölçülen** genişliğinden düzeni yeniden hesaplar. Döndürmede ya da pencere
 * yeniden boyutlandığında yalnız sütun sayısı değişir; `LazyGridState` aynı kaldığı için
 * kaydırma konumu korunur.
 */
@Composable
internal fun rememberFeedGridLayout(
    maxWidth: Dp,
    columnPreference: FeedLayout = FeedLayout.LIST,
    maxAutoColumns: Int = FEED_MAX_AUTO_COLUMNS,
    minCellWidth: Dp = FeedCardMinWidth,
    railWidth: Dp = 0.dp,
): FeedGridLayout =
    remember(maxWidth, columnPreference, maxAutoColumns, minCellWidth, railWidth) {
        feedGridLayoutFor(maxWidth, columnPreference, maxAutoColumns, minCellWidth, railWidth)
    }
