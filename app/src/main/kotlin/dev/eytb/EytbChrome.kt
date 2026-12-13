package dev.eytb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.eytb.ui.flow.ui.theme.PlayerScrimContent
import java.util.concurrent.TimeUnit

/**
 * **Chrome** — sekmeler ve sayfalar için tek ortak çerçeve. Üslup D (Flow):
 * app bar **düz** (yüzen değil), başlık `titleLarge` **bold**, alt navigasyon **`surface`**,
 * içerik `background` üstünde, kartlar `elevation 0` ve 16 dp köşeli
 * (`docs/design/v1-screens.md` §"Chrome (tabler ve sayfalar)").
 *
 * Bu dosya Flow'dan kopyalanmadı: Flow'un app bar/navigasyon bileşenleri kendi tema
 * seçici, çekmece ve katalog tiplerine bağlı. Burada ölçüler Flow'un varsayılanlarından
 * (`FlowTopBarDefaults.kt:16-41`, `FlowNavigationBar.kt:43-45`) alınmış, kod bizim.
 */

/** Sekme kimliği: iki üst düzey hedef (spec §1). */
internal enum class EytbTab { Watch, Parent }

/**
 * Flat top bar: `background`, no elevation, `titleLarge` bold.
 *
 * Insets are applied once by [EytbScreenScaffold]; the bar itself carries none.
 */
@Composable
internal fun EytbTopBar(
    title: String,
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
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        actions()
    }
}

/** `surface` renkli alt navigasyon — yüzen değil, gölgesiz. */
@Composable
internal fun EytbBottomBar(
    selected: EytbTab,
    onSelect: (EytbTab) -> Unit,
) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        NavigationBarItem(
            selected = selected == EytbTab.Watch,
            onClick = { onSelect(EytbTab.Watch) },
            icon = { EytbTabIcon(EytbTab.Watch) },
            label = { Text("İzle") },
            colors =
                NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
        )
        NavigationBarItem(
            selected = selected == EytbTab.Parent,
            onClick = { onSelect(EytbTab.Parent) },
            icon = { EytbTabIcon(EytbTab.Parent) },
            label = { Text("Ebeveyn") },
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

/**
 * Sekme ikonları, 24 dp: **oynat üçgeni** ve **kilit**. Vektör seti (Material Icons)
 * bağımlılığı eklenmedi; iki işaret Canvas'ta çiziliyor.
 */
@Composable
private fun EytbTabIcon(tab: EytbTab) {
    val tint = androidx.compose.material3.LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        when (tab) {
            EytbTab.Watch -> {
                val path =
                    Path().apply {
                        moveTo(size.width * 0.30f, size.height * 0.18f)
                        lineTo(size.width * 0.82f, size.height * 0.50f)
                        lineTo(size.width * 0.30f, size.height * 0.82f)
                        close()
                    }
                drawPath(path, tint)
            }

            EytbTab.Parent -> {
                val stroke = 2.dp.toPx()
                // Gövde: 16×10 dp yuvarlatılmış dikdörtgen, alt yarıda.
                val bodyTop = size.height * 0.46f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(size.width * 0.22f, bodyTop),
                    size = Size(size.width * 0.56f, size.height * 0.36f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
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
        }
    }
}

/**
 * Ekran çerçevesi: düz üst bar + içerik + `surface` alt sekme çubuğu.
 *
 * Sistem çubukları **bir kez** burada padleniyor (Flow'da kök `Scaffold`'un yaptığı iş),
 * böylece tek tek ekranlar inset ekleyip çift boşluk üretmiyor.
 */
@Composable
internal fun EytbScreenScaffold(
    title: String,
    tab: EytbTab,
    onSelect: (EytbTab) -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .systemBarsPadding(),
    ) {
        EytbTopBar(title = title, actions = actions)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { content() }
        EytbBottomBar(selected = tab, onSelect = onSelect)
    }
}

/** `elevation 0` kart: sıcak `surface`, 16 dp köşe, gölge yok. */
@Composable
internal fun EytbCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.padding(12.dp)) { content() }
    }
}

/** Kart başlığı: `titleMedium` (16/20) — bölüm başlığı olarak. */
@Composable
internal fun EytbSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * **Kalan bütçe rozeti** — Flow'da yok, bizim ürünümüz (`11 dk`).
 *
 * Oynatıcıda scrub'ın sağında, feed'de üst barda. Süre bitmişse `0 dk` yazar; boşluk
 * değil, çünkü "hiç gösterilmemesi" bir bilgi eksikliği gibi okunur.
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

/** "Son güncelleme: 12 dk önce" için kaba, kısa etiket. */
internal fun elapsedLabel(ageMillis: Long): String {
    val minutes = TimeUnit.MILLISECONDS.toMinutes(ageMillis.coerceAtLeast(0L))
    return when {
        minutes < 1 -> "az önce"
        minutes < 60 -> "$minutes dk önce"
        minutes < 60 * 24 -> "${minutes / 60} sa önce"
        else -> "${minutes / (60 * 24)} gün önce"
    }
}

/** Separator dot used in the freshness strip and metadata lines. */
internal const val DOT = " · "
