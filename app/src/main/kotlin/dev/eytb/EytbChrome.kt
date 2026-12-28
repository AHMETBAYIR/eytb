package dev.eytb

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent

/**
 * **Chrome** — sekmeler ve sayfalar için tek ortak çerçeve. Üslup D (Flow):
 * app bar **düz** (yüzen değil), başlık `titleLarge` **bold**, alt navigasyon **`surface`**,
 * içerik `background` üstünde, kartlar `elevation 0` ve 16 dp köşeli
 * (`docs/design/v1-screens.md` §"Chrome (tabler ve sayfalar)").
 *
 * Bu dosya Flow'dan kopyalanmadı: Flow'un app bar/navigasyon bileşenleri kendi tema
 * seçici, çekmece ve katalog tiplerine bağlı. Burada ölçüler Flow'un varsayılanlarından
 * (`FlowTopBarDefaults.kt:16-41`, `FlowNavigationBar.kt:43-45`) alınmış, kod bizim.
 *
 * ## Beş sekme sabittir (spec §Navigasyon)
 *
 * `İzle` · `Kanallar` · `Geçmiş` · `Listeler` · `Ebeveyn`. Sayı ürün kararı: beş, YouTube'un
 * kendi düzeniyle aynı büyüklükte ve her sekme tek bir soruya cevap veriyor. Arama bir
 * sekme **değil** (feed'in üstünde bir alan), o yüzden altıncı yok.
 */

/** Sekme kimliği — beşi de üst düzey hedef. */
internal enum class EytbTab(val label: String) {
    Watch("İzle"),
    Channels("Kanallar"),
    History("Geçmiş"),
    Lists("Listeler"),
    Parent("Ebeveyn"),
}

/**
 * Flat top bar: `background`, no elevation, `titleLarge` bold.
 *
 * [onBack] verilirse solda geri oku çıkar: bir sekmenin **iç** sayfası (kanal videoları)
 * sekme kökünden bu oku ayırt ediyor. Sekme köklerinde geri oku yok — kökte "geri"
 * gidilecek bir yer yok.
 *
 * Insets are applied once by [EytbScreenScaffold]; the bar itself carries none.
 */
@Composable
internal fun EytbTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            Box(
                modifier =
                    Modifier
                        .size(EytbMetrics.TouchTarget)
                        .clickable(onClick = onBack)
                        .semantics { contentDescription = "Geri" },
                contentAlignment = Alignment.Center,
            ) {
                EytbBackIcon()
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        // Profil göstergesi: **tek** yerde çiziliyor, yedi ekrana parametre taşımadan.
        // Yalnız `profiles.size > 1` iken dolu (seçim ekranıyla aynı kural).
        LocalProfileChrome.current?.let { chrome ->
            ProfileChip(chrome = chrome)
        }
        actions()
    }
}

/** `surface` renkli alt navigasyon — yüzen değil, gölgesiz. Beş sekme, tek döngü. */
@Composable
internal fun EytbBottomBar(
    selected: EytbTab,
    onSelect: (EytbTab) -> Unit,
) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        for (tab in EytbTab.entries) {
            NavigationBarItem(
                selected = selected == tab,
                onClick = { onSelect(tab) },
                icon = { EytbTabIcon(tab) },
                label = {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                },
                colors =
                    NavigationBarItemDefaults.colors(
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
            )
        }
    }
}

/**
 * **Yan gezinme rayı** — geniş pencerede alt çubuğun yerini alır (ticket 38).
 *
 * Ölçüler uydurulmadı: ray genişliği 80 dp, `NavigationRailItem`'in kendi genişliği de 80 dp
 * (M3 `NavigationRailCollapsedTokens.narrowContainerWidth`), yani ticket'ın istediği 72–80 dp
 * aralığının içinde ve "kompakt" olması **dokunma hedefini küçültmüyor**: her öğe rayın tam
 * genişliğini kaplar (80 × ≥56 dp, [EytbMetrics.TouchTarget] 48 dp tabanının üstünde).
 * Etiketler ray üzerinde `labelSmall` (Flow'un `labelSmall`'ı 11/16) — küçük ama okunur.
 *
 * Aktif hedef göstergesi alt çubukla **aynı** renkler: `primaryContainer` pill, `onPrimaryContainer`
 * ikon, `onSurface` etiket. Zemin `surface` (koyu temada `#1D1D1D`, ışıkta krem) — yani
 * çubuğun zemini, dolayısıyla iki düzen arasında renk sıçraması yok.
 *
 * `Ebeveyn` hedefinin **kilit rozeti** burada da görünür: ikon [EytbTabIcon]'dan geliyor, ray
 * için ayrı bir çizim yok, yani rozet kaybolmuyor.
 *
 * ## Neden kaydırılabilir
 *
 * Beş öğe etiketleriyle ~320 dp dikey istiyor. Telefon yatayda (inset'ler çıktıktan sonra)
 * bundan yüksek, ama büyük yazı tipi ölçeğinde ya da çok alçak bir çoklu pencere şeridinde
 * sığmayabilir. Flow orada fazla sekmeleri "Daha fazla" menüsüne alıyor; beş sekme için o
 * makine gereksiz — ray sığdığında hiç kaydırma yok, sığmadığında kırpılmak yerine kayıyor.
 */
@Composable
internal fun EytbNavigationRail(
    selected: EytbTab,
    onSelect: (EytbTab) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .width(EytbMetrics.NavigationRailWidth)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState()),
    ) {
        NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
            // İnset'ler [EytbScreenScaffold]'ta bir kez uygulanıyor.
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            for (tab in EytbTab.entries) {
                NavigationRailItem(
                    selected = selected == tab,
                    onClick = { onSelect(tab) },
                    icon = { EytbTabIcon(tab) },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    },
                    colors =
                        NavigationRailItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                )
            }
        }
    }
}

/**
 * Sekme ikonları, 24 dp — hepsi Canvas'ta çiziliyor: vektör seti (Material Icons)
 * bağımlılığı eklenmedi, çünkü ihtiyaç beş küçük işaret.
 *
 * - `İzle` — oynat üçgeni
 * - `Kanallar` — iki kanal satırı (yuvarlak + çubuk)
 * - `Geçmiş` — saat
 * - `Listeler` — üç maddeli liste
 * - `Ebeveyn` — kilit
 *
 * Bu ikonlar **tek kaynak**: alt çubuk da yan ray da [EytbTabIcon] çağırıyor, yani
 * `Ebeveyn` kilit rozeti hangi düzende olursa olsun aynı işaretin kendisi (ticket 38).
 */
@Composable
private fun EytbTabIcon(tab: EytbTab) {
    val tint = androidx.compose.material3.LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        when (tab) {
            EytbTab.Watch -> drawPlayGlyph(tint)
            EytbTab.Channels -> drawChannelsGlyph(tint)
            EytbTab.History -> drawClockGlyph(tint)
            EytbTab.Lists -> drawListGlyph(tint)
            EytbTab.Parent -> drawLockGlyph(tint)
        }
    }
}

/** Geri oku: gövde çizgisi + baş. */
@Composable
private fun EytbBackIcon() {
    val tint = androidx.compose.material3.LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        val stroke = 2.dp.toPx()
        val midY = size.height * 0.5f
        drawLine(
            color = tint,
            start = Offset(size.width * 0.22f, midY),
            end = Offset(size.width * 0.80f, midY),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.22f, midY),
            end = Offset(size.width * 0.46f, midY - size.height * 0.22f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(size.width * 0.22f, midY),
            end = Offset(size.width * 0.46f, midY + size.height * 0.22f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawPlayGlyph(tint: Color) {
    val path =
        Path().apply {
            moveTo(size.width * 0.30f, size.height * 0.18f)
            lineTo(size.width * 0.82f, size.height * 0.50f)
            lineTo(size.width * 0.30f, size.height * 0.82f)
            close()
        }
    drawPath(path, tint)
}

private fun DrawScope.drawChannelsGlyph(tint: Color) {
    val radius = 2.4.dp.toPx()
    val barHeight = 2.6.dp.toPx()
    for (rowY in listOf(0.30f, 0.70f)) {
        val centerY = size.height * rowY
        drawCircle(color = tint, radius = radius, center = Offset(size.width * 0.24f, centerY))
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.42f, centerY - barHeight / 2f),
            size = Size(size.width * 0.34f, barHeight),
            cornerRadius = CornerRadius(barHeight / 2f),
        )
    }
}

private fun DrawScope.drawClockGlyph(tint: Color) {
    val stroke = 2.dp.toPx()
    val radius = size.minDimension * 0.34f
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    drawCircle(color = tint, radius = radius, center = center, style = Stroke(width = stroke))
    drawLine(
        color = tint,
        start = center,
        end = Offset(center.x, center.y - radius * 0.62f),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = tint,
        start = center,
        end = Offset(center.x + radius * 0.58f, center.y),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawListGlyph(tint: Color) {
    val dotRadius = 1.4.dp.toPx()
    val barHeight = 2.4.dp.toPx()
    for (rowY in listOf(0.26f, 0.50f, 0.74f)) {
        val centerY = size.height * rowY
        drawCircle(color = tint, radius = dotRadius, center = Offset(size.width * 0.22f, centerY))
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.38f, centerY - barHeight / 2f),
            size = Size(size.width * 0.40f, barHeight),
            cornerRadius = CornerRadius(barHeight / 2f),
        )
    }
}

private fun DrawScope.drawLockGlyph(tint: Color) {
    val stroke = 2.dp.toPx()
    // Gövde: 16×10 dp yuvarlatılmış dikdörtgen, alt yarıda.
    val bodyTop = size.height * 0.46f
    drawRoundRect(
        color = tint,
        topLeft = Offset(size.width * 0.22f, bodyTop),
        size = Size(size.width * 0.56f, size.height * 0.36f),
        cornerRadius = CornerRadius(2.dp.toPx()),
    )
    // Kanca: gövdenin üstünden geçen yay.
    drawArc(
        color = tint,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(size.width * 0.31f, size.height * 0.20f),
        size = Size(size.width * 0.38f, size.height * 0.42f),
        style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
}

/**
 * Ekran çerçevesi: düz üst bar + içerik + gezinme.
 *
 * **Dar pencerede** gezinme altta (`surface` alt çubuk, bugüne kadarki düzen); **geniş pencerede**
 * solda **dar bir ray** ([EytbNavigationRail]) ve alt çubuk **hiç çizilmiyor** — yatayda kazanılan
 * ~80 dp doğrudan içeriğe kalıyor (ticket 38). Karar [usesNavigationRail]'de ve **yalnız ölçülen
 * genişliğe** bakıyor, yönelime değil: çoklu pencerede yarım ekran telefon dar kalır, katlanabilir
 * açıldığında ray kendiliğinden gelir.
 *
 * ## Döndürmede durum korunur
 *
 * `content()` **tek** çağrı yerinde: ray ve alt çubuk yalnızca etrafındaki yuvalarda değişiyor,
 * yani içeriğin `remember`/`rememberSaveable` grubu (seçili ekran, kaydırma konumu) yeniden
 * kurulmuyor. Etkinlik `configChanges` taşıdığı için döndürme zaten aktiviteyi yeniden kurmuyor
 * (`AndroidManifest.xml`); buradaki tek risk yapısal olurdu, o da bu yüzden tek çağrı yeri.
 *
 * Sistem çubukları **bir kez** burada padleniyor (Flow'da kök `Scaffold`'un yaptığı iş),
 * böylece tek tek ekranlar inset ekleyip çift boşluk üretmiyor. Ray kendi inset'ini
 * uygulamıyor (`WindowInsets(0)`), yoksa çift padler.
 */
/*
 * ## Geri tuşu: tek politika
 *
 * Cihazda görülen hata (2026-12-14): feed başlığından **arama** açıldı, klavye açıkken üst
 * üste iki geri basıldı → uygulama arka plana düştü (Termux öne geldi). Sebep tek bir
 * basışın **iki iş** yapması: IME'yi kapatan basış aynı anda sayfadan da çıkarınca ikinci
 * basış **sekme köküne** düşüyor, orada dinleyici yok ve sistem etkinliği bitiriyor.
 *
 * Ayrım artık klavyenin görünürlüğünde ve tek yerde: [backDecision].
 */

/** Geri basışında ne yapılacağı — dört değil **iki** iş var; "çıkış" dinleyici yokken olur. */
internal enum class BackDecision {
    /** Klavye açık: yalnız IME kapanır, durak **değişmez**. */
    HideKeyboard,

    /** Klavye kapalı: iç sayfadan çıkılır; sekme kökünde dinleyici yok = uygulamadan çıkış. */
    Leave,
}

/**
 * Tek geri politikası: **klavye açıksa önce klavye kapanır**, sayfa yerinde kalır.
 *
 * Neden uygulama kararı: IME'nin geri tuşunu yutmasına güvenilmiyor — cihaz ölçümünde hızlı
 * iki basışta basışın biri hem IME'yi kapatıp hem sayfadan çıkardı (yukarıdaki not).
 */
internal fun backDecision(imeVisible: Boolean): BackDecision =
    if (imeVisible) BackDecision.HideKeyboard else BackDecision.Leave

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EytbScreenScaffold(
    title: String,
    tab: EytbTab,
    onSelect: (EytbTab) -> Unit,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    /**
     * **Okuma ölçüsü** (ticket 58): gövde >840 dp'de 720 dp'yi geçmiyor, ortalanıyor.
     *
     * Eşik altında ve bilinmeyen genişlikte [ReadingMeasure] **hiçbir düğüm eklemiyor**; yani
     * bugünkü telefon düzeni kompozisyon ağacı bakımından aynı (aynı composable'lar, aynı
     * anahtarlar). Yalnız uzun metin/ayar ekranları (`Ebeveyn`, `Geçmiş`, `Listeler`) açıyor:
     * ızgaralar ve oynatıcı geniş ekranda **geniş kalmalı**, satır listeleri kalmamalı.
     */
    readingMeasure: Boolean = false,
    /**
     * **İki panel** (ticket 58): doluysa `content` solda sabit genişlikte, bu sağda çiziliyor.
     *
     * Karar `EytbRoot`'ta veriliyor (pencere genişliği, `docs/research/adaptive-tv.md` §2.3),
     * çerçeve burada: iki panel **tek** bir `EytbScreenScaffold`ın içinde, çünkü iki ayrı
     * `Screen` durağına iki ayrı çerçeve çizmek çift ray/çift üst çubuk demek olurdu.
     * `null` = tek panel: eşik altında ağaç bugünküyle aynı.
     */
    secondPane: (@Composable () -> Unit)? = null,
    /** Sol panelin genişliği (çift panelde). */
    paneStartWidth: Dp = ChannelListPaneWidth,
    content: @Composable () -> Unit,
) {
    if (onBack != null) {
        // Sistem geri tuşu ve geri jesti de aynı yoldan çıksın: yoksa bir sekmenin **iç**
        // sayfası açıkken geri basmak etkinliği kapatır (uygulamadan çıkar).
        val imeVisible = WindowInsets.isImeVisible
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        BackHandler {
            when (backDecision(imeVisible)) {
                // Odağı da bırak: yoksa klavye bir sonraki dokunuşta kendiliğinden geri gelir.
                BackDecision.HideKeyboard -> {
                    focusManager.clearFocus(force = true)
                    keyboard?.hide()
                }
                BackDecision.Leave -> onBack()
            }
        }
    }
    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding(),
    ) {
        val windowWidth = windowWidthOr(maxWidth)
        // **Tek ölçüm** (ticket 58): çift panel kararı `EytbRoot`'ta, ekranların **üstünde**
        // veriliyor (iki panel iki ayrı `Screen` durağının gövdesi). Oradan gelen sayı varsa
        // o kullanılıyor; yoksa (önizleme, izole test) kendi ölçtüğümüz genişlik. İki eşik
        // ayrışmasın: ızgara, ray ve okuma ölçüsü hep aynı sayıya bakıyor.
        val rail = usesNavigationRail(windowWidth)
        // **Tek karar** (ticket 54): aşağıdaki her ekran, ızgaralar dahil, gezinmenin baktığı
        // **aynı** pencere genişliğini ve rayın maliyetini buradan okuyor. Izgara kendi içerik
        // genişliğiyle karar verseydi ray açıldığı an eşiğin altına düşer ve 600 dp'de tek sütun +
        // marj 0 çıkardı (`docs/research/adaptive-tv.md` §2.2).
        val contentInsets =
            ContentInsets(
                windowWidth = windowWidth,
                railWidth = if (rail) EytbMetrics.NavigationRailWidth else 0.dp,
            )
        CompositionLocalProvider(LocalContentInsets provides contentInsets) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (rail) {
                    EytbNavigationRail(selected = tab, onSelect = onSelect)
                }
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    EytbTopBar(title = title, onBack = onBack, actions = actions)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val second = secondPane
                        if (second == null) {
                            // Okuma ölçüsü (ticket 58): kapalıyken `ReadingMeasure` hiçbir düğüm
                            // eklemiyor, yani eşik altında ağaç bugünküyle aynı.
                            if (readingMeasure) ReadingMeasure { content() } else content()
                        } else {
                            TwoPaneLayout(
                                startWidth = paneStartWidth,
                                start = { if (readingMeasure) ReadingMeasure { content() } else content() },
                                end = second,
                            )
                        }
                    }
                    if (!rail) {
                        EytbBottomBar(selected = tab, onSelect = onSelect)
                    }
                }
            }
        }
    }
}

/** `elevation 0` kart: sıcak `surface`, 16 dp köşe, ince `outline` sınırı, 16 dp iç boşluk. */
@Composable
internal fun EytbCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.padding(16.dp)) { content() }
    }
}

/** Kart başlığı: `titleMedium` (16/20), yarı kalın — bölüm başlığı olarak. */
@Composable
internal fun EytbSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * **Kalan bütçe rozeti** — Flow'da yok, bizim ürünümüz (`11 dk`).
 *
 * Oynatıcıda scrub'ın sağında, feed'de ve kanal listesinde üst barda. Süre bitmişse `0 dk`
 * yazar; boşluk değil, çünkü "hiç gösterilmemesi" bir bilgi eksikliği gibi okunur.
 */
@Composable
internal fun EytbBudgetChip(
    remainingMinutes: Long?,
    modifier: Modifier = Modifier,
    onPlayer: Boolean = false,
) {
    if (remainingMinutes == null) return
    val container =
        if (onPlayer) Color(0x33FFFFFF) else MaterialTheme.colorScheme.primaryContainer
    val content = if (onPlayer) PlayerScrimContent else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        modifier = modifier.height(28.dp),
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content,
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                text = "$remainingMinutes dk",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

/** Separator dot used in the freshness strip and metadata lines. */
internal const val DOT = " · "
