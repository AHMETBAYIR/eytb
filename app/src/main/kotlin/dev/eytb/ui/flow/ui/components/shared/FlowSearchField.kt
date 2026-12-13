/*
 * Kaynak: Flow (GPL-3.0), ui/components/shared/FlowSearchField.kt
 * eytb'ye uyarlanmıştır: paket adı, ikon kaynağı, dil.
 * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * Özellik çıkarımı (ADR-0005: kullanmadığımız her şey silinir):
 *
 * - **`TextFieldState` (alternatif API) → `TextFieldValue`.** Flow'un sürümü `BasicTextField(state =)`
 *   kullanıyor; eytb'nin ekranı sorguyu `rememberSaveable` ile taşıyor ve debounce'u
 *   `snapshotFlow` yerine düz bir `LaunchedEffect` ile kuruyor. Davranış aynı, dikiş daha basit.
 * - **`PrivateKeyboard` (incognito klavye) çıkarıldı.** eytb arama geçmişi **tutmuyor**
 *   (`SearchScreen.kt`), yani klavye öğrenmesini ayrıca kapatmak için saklanacak bir sorgu yok.
 * - **D-pad / uzaktan kumanda dalı çıkarıldı** (`LocalDpadNavigation` Flow'a ait; eytb kol/el
 *   cihazı hedefliyor).
 * - **`Icons.Rounded.*` → [FlowGlyphs].** eytb'de Material Icons bağımlılığı yok.
 * - **`R.string` → düz Türkçe.** Arayüz dili Türkçe, çeviri katmanı yok.
 * - **`QueryEchoFilter` + `String` aşırı yüklemesi çıkarıldı**: tek aşırı yükleme kaldı
 *   ([FlowSearchField]), çağıran metni kendisi tutuyor.
 *
 * Geometri Flow'dan geldiği gibi: 40 dp hap, `surfaceContainerHigh` zemin, `extraLarge` köşe,
 * sağda temizle düğmesi.
 */

/**
 * Uygulamanın **tek** arama alanı: sorguyu, temizle düğmesini ve yüzeyin yanına koymak
 * istediği her şeyi taşıyan ince bir hap.
 *
 * `BasicTextField` üzerine kurulu, `SearchBarDefaults.InputField` üzerine değil: o API'nin
 * her aşırı yüklemesi içinde `Modifier.sizeIn(minWidth = 360.dp, minHeight = 56.dp, …)`
 * uyguluyor ve yükseklik parametresi sunmuyor — 40 dp'lik hap o yoldan elde edilemiyor.
 * Şekil, renk, tipografi ve hareket yine temadan geliyor.
 *
 * @param onSearch klavyenin **ara** tuşu. Sonuç zaten yazarken geliyor (250 ms debounce);
 *   bu geri çağrı yalnız klavyeyi kapatmak için değil, "aradım" niyetini bildirmek için var.
 */
@Composable
fun FlowSearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
    onClear: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.extraLarge
    Surface(
        modifier = modifier.height(PillHeight),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier =
                Modifier.padding(
                    start = if (leadingIcon != null) PillLeadingPadding else PillStartPadding,
                    end = PillEndPadding,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(modifier = Modifier.width(PillItemSpacing))
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier),
                    textStyle =
                        LocalTextStyle.current.merge(
                            MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        ),
                    singleLine = true,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                )
            }

            if (value.text.isNotEmpty()) {
                IconButton(
                    onClick = {
                        onValueChange(TextFieldValue("", TextRange.Zero))
                        onClear?.invoke()
                    },
                    modifier = Modifier.size(ClearButtonSize),
                ) {
                    Icon(
                        imageVector = FlowGlyphs.Close,
                        contentDescription = "Temizle",
                    )
                }
            }

            trailingContent?.invoke(this)
        }
    }
}

private val PillHeight = 40.dp
private val PillStartPadding = 16.dp
private val PillLeadingPadding = 12.dp
private val PillEndPadding = 4.dp
private val PillItemSpacing = 8.dp
private val ClearButtonSize = 32.dp
