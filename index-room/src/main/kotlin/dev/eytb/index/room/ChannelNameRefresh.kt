package dev.eytb.index.room

import dev.eytb.index.TurkishFold
import dev.eytb.policy.ChannelId

/**
 * **Kanal yeniden adlandırması**nın arama tarafı (ticket 47).
 *
 * ## Sorun
 *
 * `video` satırları `INSERT OR IGNORE` ile yazılıyor: var olan bir video **hiç** güncellenmez.
 * Kanal YouTube'da adını değiştirdiğinde (`channel.name` güncellenir) videoların
 * `channel_name_folded` gölgesi **eski** adda kalıyordu. Arama kanal adıyla eşleştiği için
 * (indeksin ikinci sütunu) çocuk yeni adı yazdığında **hiçbir şey** bulamıyordu — tek
 * keşif yolunun sessizce kırılması.
 *
 * ## Kural: iki katmanlı "yalnız değiştiyse"
 *
 * 1. **Bu sınıf:** ad hiç değişmediyse yazma çağrısı **yapılmaz** (tarama her turda
 *    `track()` çağırıyor; binlerce satır için her turda bir `UPDATE` koşmamalı).
 * 2. **SQL:** yazma zaten `AND channel_name_folded != :folded` ile süzülüyor
 *    ([IndexDao.renameChannelFolded]) — kısmen kaymış satırlar onarılır, doğru olanlar
 *    yazılmaz, `video_fts` trigger'ı yalnız gerçekten değişen satırlar için çalışır.
 *
 * Katlama **tek kaynaktan** ([TurkishFold]): yazma yolu (`VideoSummary.toEntity`) ve sorgu
 * yolu (`TurkishFold.toMatchQuery`) aynı fonksiyondan geçmezse ad asla eşleşmezdi.
 *
 * @param writeFoldedName `UPDATE video SET channel_name_folded = ? WHERE channel_id = ? AND …`
 *   — dönen sayı **yazılan** satır sayısı. Seam: karar (yukarıdaki 1) JVM'de Room olmadan
 *   test edilebilsin diye tek metotluk bir fonksiyon olarak geçiyor; gerçek yazma Room'un
 *   DAO'su.
 */
internal class ChannelNameRefresh(
    private val writeFoldedName: (channelId: String, folded: String) -> Int,
) {

    /**
     * Videoların katlanmış kanal adını [newName]'e çeker.
     *
     * @return yazılan satır sayısı; ad **değişmediyse** `null` — hiç sorgu koşmadı.
     */
    fun apply(channel: ChannelId, previousName: String, newName: String): Int? =
        if (previousName == newName) {
            null
        } else {
            writeFoldedName(channel.value, TurkishFold.fold(newName))
        }
}
