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
 * ## Alan sırası (ticket 68)
 *
 * **başlık → kanal → tarih → süre.** Sıra bu fonksiyonun *imzasıyla* sabit: çağıran alanları
 * adlandırarak verir, dizemez. Ticket 68 öncesi beş yüzey üç ayrı üreticiden besleniyordu
 * (feed `başlık, kanal, süre` · kanal sayfası `başlık, tarih, süre` · ızgara/sıra
 * `başlık, kanal/tarih, süre`) — aynı listede iki komşu kart farklı şekilde okunuyordu.
 *
 * ## Atlama kuralları
 *
 * - Boş/`null` alan **yazılmaz** (kanal adı bilinmiyorsa alan atlanır).
 * - Süre bilinmiyorsa alan atlanır: `--:--` bir yer tutucudur, "süre yok" diye okunmaz
 *   (ticket 20'nin rozeti hiç basmama kararıyla aynı).
 * - **Kesme yok.** Görsel `maxLines`/`overflow` kırpması yerinde kalır ama *okunan* etiket
 *   her zaman tamdır: `op ui` çıktısındaki `"…"` konuşulan etikete sızmaz.
 */
internal fun cardCaption(
    title: String,
    channel: String? = null,
    date: String? = null,
    duration: String? = null,
): String =
    listOf(title, channel, date, duration)
        .mapNotNull { it?.trim() }
        .filter { it.isNotEmpty() && it !in UNKNOWN_DURATION_TEXTS }
        .distinct()
        .joinToString(", ")

/** Bilinmeyen sürenin ekrandaki yazımı (`EytbFormat`); künyeye hiç girmez. */
internal const val UNKNOWN_DURATION_TEXT = "--:--"

/**
 * Bilinmeyen sürenin bütün yazımları: `EytbFormat` bugün `--:--` üretiyor, `0:00` ise
 * "süre gerçekten sıfır" ile "süre bilinmiyor" ayrımını yapamayan eski/alternatif yol.
 * İkisi de künyeye girmez — bir yer tutucu konuşulmaz.
 */
internal val UNKNOWN_DURATION_TEXTS = setOf(UNKNOWN_DURATION_TEXT, "-:--", "0:00", "00:00")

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
