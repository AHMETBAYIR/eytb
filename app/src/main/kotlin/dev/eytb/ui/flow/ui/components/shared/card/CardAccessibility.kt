/*
 * eytb GPL-3.0. Kaynak fikir: Flow (GPL-3.0), MediaThumbnail.kt (dekoratif görsel).
 * Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.components.shared.card

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * Bir video kartının **künyesi**: tek metin, tek okunuş (parity #18, `feed-cards.md` #4).
 *
 * Sorun şuydu: thumbnail'ın `contentDescription`'ı ile altındaki başlık ve kanal satırı
 * **aynı bilgiyi iki kez** okuyordu — TalkBack "Başlık, kanal, 3 gün önce" dedikten sonra
 * aynı başlığı bir daha söylüyordu. Kural artık tek yerde: görsel dekoratif, künyeyi **kart
 * satırı** bir kez yayınlar.
 *
 * Sıra: başlık → ikinci satır (kanal/kanal · tarih) → rozet. Boş ve yinelenen parçalar
 * atılır (`--:--` bilinmeyen süre demek: "süre yok" diye okunmaz).
 */
internal fun cardCaption(
    title: String,
    secondary: String? = null,
    badge: String? = null,
): String =
    listOf(title, secondary, badge)
        .filterNotNull()
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != UNKNOWN_DURATION_TEXT }
        .distinct()
        .joinToString(", ")

/** Bilinmeyen sürenin ekrandaki yazımı (`EytbFormat`); künyeye hiç girmez. */
internal const val UNKNOWN_DURATION_TEXT = "--:--"

/**
 * Kartın **tıklanabilir** düğümüne künyeyi yazar.
 *
 * `mergeDescendants = true` tek düğüm üretir; `contentDescription` onu tek cümle yapar.
 * `Role.Button`: TalkBack "düğme" desin — bugün tıklanabilir kart "düğme" diye
 * duyurulmuyordu, yalnız "çift dokunun" ipucu geliyordu.
 */
internal fun Modifier.cardSemantics(caption: String): Modifier =
    this.semantics(mergeDescendants = true) {
        contentDescription = caption
        role = Role.Button
    }

/**
 * Kartın *içindeki* metinleri susturur: künye [cardSemantics] ile bir kez okunuyor, çocuklar
 * da okunsaydı aynı bilgi ikinci kez gelirdi.
 */
internal fun Modifier.cardContentHidden(): Modifier = this.clearAndSetSemantics { }
