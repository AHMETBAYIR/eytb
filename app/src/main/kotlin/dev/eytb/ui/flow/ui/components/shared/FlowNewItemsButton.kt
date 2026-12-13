/*
 * Kaynak: Flow (GPL-3.0), app/src/main/java/io/github/aedev/flow/ui/components/shared/FlowNewItemsButton.kt
 * eytb'ye uyarlanmıştır: paket, ikon yuvası, animasyon, özellik çıkarımı.
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı — Flow'dan **alınmayanlar** ve nedenleri:
 *
 * - **Yana kaydırıp kapatma** (`SwipeToDismissBox` + `customActions` + `dismissed` durumu):
 *   düğme bizde kendiliğinden kayboluyor — liste başına dönüldüğü an koşul (`visible`) düşüyor.
 *   Yani "elle kapat" ikinci, gereksiz bir yol olurdu; ADR-0005 gereği ölü özellik bırakılmadı.
 * - **M3 Expressive küçük ölçüler** (`ButtonDefaults.ExtraSmallContainerHeight` vb.): bizim
 *   material3 sürümünde deneysel API. M3'ün varsayılan yüksekliği (40 dp) + dokunma hedefi
 *   (Compose'un `minimumInteractiveComponentSize`'ı 48 dp) aynı sonucu deneysel API'siz verir.
 * - **`MaterialTheme.motionScheme`** (Expressive): yerine kararlı `tween`/`scaleIn` —
 *   `FlowInteractionModifiers` de aynı sebeple `androidx.compose.animation.core` kullanıyor.
 * - İkon **`FlowGlyphs.ArrowUp`**: projede `material-icons-extended` bağımlılığı yok
 *   (`FlowGlyphs.kt` başlığı), Flow'un `Icons.Rounded.ArrowUpward`'ı buraya taşınamaz.
 */

/**
 * Listenin üstünde beliren **"Yeni videolar (3)"** düğmesi (ticket 13).
 *
 * Sözleşme: çağıran `visible`'ı "yeni öğe var **ve** liste başında değil" olarak verir,
 * `onClick` listeyi başa kaydırır. Düğme kendi durumunu tutmaz — tek kaynak liste
 * konumu, yoksa "gösterdim ama artık gereksiz" durumu ayrışırdı.
 */
@Composable
fun FlowNewItemsButton(
    visible: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = FlowGlyphs.ArrowUp,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(FADE_IN_MILLIS)) + scaleIn(tween(FADE_IN_MILLIS), initialScale = 0.92f),
        exit = fadeOut(tween(FADE_OUT_MILLIS)),
        modifier = modifier.padding(top = 8.dp),
    ) {
        Button(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(6.dp))
            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

private const val FADE_IN_MILLIS = 160
private const val FADE_OUT_MILLIS = 120
