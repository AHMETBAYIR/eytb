package dev.eytb

import java.util.Locale

/**
 * **Kanal adı gösterimi — tek yer** (ticket 71).
 *
 * ## Sorun
 *
 * Cihazda ölçüldü (2026-12-14, tablet iki panel): adı henüz bilinmeyen bir kanal
 * listede `UC4QobU6STFB0P…` olarak görünüyordu, avatar harfi de `U` idi. Çocuk,
 * uygulamanın iç işareti olan **ham kanal kimliğini** okuyordu. Sebepler yüzey başına
 * ayrıydı: `ChannelsTab` `?: id.value`, `ParentScreen` `?: channel.value`, indirme satırı
 * `null`, arama `null`… yani beş yüzey **beş ayrı** yedek üretiyordu (biri ham kimlik,
 * öteki boşluk). Ticket 68'in dersi aynıydı: aynı bilgi iki üreticiden beslenirse
 * yüzeyler ayrışır.
 *
 * ## Kural
 *
 * - **Hiçbir kullanıcı yüzeyi ham `UC…` kimliği basmaz.** Ne liste, ne kanal sayfası
 *   başlığı, ne arama, ne indirme satırı, ne feed/kuyruk kartı.
 * - Ad bilinmiyorsa başlık **[UNKNOWN_CHANNEL_NAME]**, avatar harfi
 *   **[UNKNOWN_CHANNEL_LETTER]**. İkisi de bu dosyada; yüzeyler kendi yedeğini icat etmez.
 * - **Ad uydurulmaz.** "Son videonun başlığından kanal adı çıkarmak" bir uydurmadır ve
 *   burada yapılmaz: bilinmeyen ad, bilinmeyen olarak yazılır. Ad sonradan gelirse
 *   (ticket 47'nin `track()` yeniden adlandırması + `revision`) yüzey **tazelenir** —
 *   fonksiyon saf olduğu için çağıran tazelendiğinde metin de tazelenir, ayrı bir
 *   "önbelleğe alınmış ad" yok.
 * - Ham kimliğin *ad olarak* yazılmış olması da yakalanır ([isRawChannelId]): depoda bir
 *   kanalın adı kimliğe eşitse (eski `?: id.value` yazımı), yüzey yine `Kanal` der.
 */
internal const val UNKNOWN_CHANNEL_NAME = "Kanal"

/** Ad bilinmiyorken avatar bloğundaki harf: [UNKNOWN_CHANNEL_NAME]'in baş harfi. */
internal const val UNKNOWN_CHANNEL_LETTER = "K"

/** YouTube kanal kimliği: `UC` + 22 karakter, boşluksuz. */
private val RAW_CHANNEL_ID = Regex("^UC[A-Za-z0-9_-]{20,30}$")

/**
 * Metin **ham kanal kimliği** mi? (`UC4QobU6STFB0P…`)
 *
 * Bir kanal *adı* pratikte `UC…` diye başlayıp boşluksuz 24 karakter sürmez; bu yüzden
 * bu kalıp ad alanına sızmış bir kimliği güvenle ayırır. `@handle` buraya girmez.
 */
internal fun isRawChannelId(value: String?): Boolean {
    val trimmed = value?.trim().orEmpty()
    return RAW_CHANNEL_ID.matches(trimmed)
}

/**
 * Kanalın **gösterilecek adı**. Yüzeylerin hepsi buradan geçer.
 *
 * @param name depodan/ağdan gelen ad; `null`/boş/ham kimlik ise bilinmiyor sayılır.
 * @param channelId kanal kimliği — yalnız `name` alanına kimliğin sızmış olması hâlini
 *   belgelemek ve elemek için; **hiçbir koşulda geri döndürülmez**.
 * @return gerçek ad ya da [UNKNOWN_CHANNEL_NAME]; asla ham kimlik, asla boş metin.
 */
internal fun channelDisplayName(name: String? = null, channelId: String? = null): String {
    val trimmed = name?.trim().orEmpty()
    val id = channelId?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == id || isRawChannelId(trimmed)) return UNKNOWN_CHANNEL_NAME
    return trimmed
}

/**
 * Avatar bloğundaki **baş harf(ler)**: en fazla iki harf, ad bilinmiyorsa [UNKNOWN_CHANNEL_LETTER].
 *
 * Ad bilinmiyorken eski davranış `UC4Q…`'in ilk harfi olan `U` idi — yani çocuk hem adı
 * hem harfi kimlikten okuyordu. Artık bilinmeyen ad **tek** yazımla geliyor: `Kanal` → `K`.
 */
internal fun channelInitials(name: String?): String {
    val display = channelDisplayName(name)
    if (display == UNKNOWN_CHANNEL_NAME) return UNKNOWN_CHANNEL_LETTER
    return display
        .split(' ', '\u00A0')
        .filter { it.isNotBlank() }
        .take(2)
        .map { it.first().uppercase(Locale.forLanguageTag("tr")) }
        .joinToString("")
        .ifEmpty { UNKNOWN_CHANNEL_LETTER }
}
