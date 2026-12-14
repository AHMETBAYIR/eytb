package dev.eytb

import android.content.Context
import dev.eytb.policy.ChannelId
import java.time.Instant

/**
 * **Kanal listesinin son bilinen anlık görüntüsü** — çevrimdışı açılış için.
 *
 * Ticket 19'un kabul şartı: *"Kanal listesi çevrimdışıyken de açılır (son bilinen anlık
 * görüntü + uyarı)."* Anlık görüntü bellekte tutulsaydı, uçak modunda **soğuk** açılışta
 * elde hiçbir şey olmazdı — yani şart, tanımı gereği kalıcı bir yerde durmalı. Bu yüzden
 * `SharedPreferences`.
 *
 * ## Neden yalnızca "son video anı"
 *
 * Kanal satırının ihtiyacı tek bir gerçek: **son videonun yayın anı**. Göreli metin
 * ("2 gün önce") bundan ve o anki saatten türetilir (`:gate/UploadedAtText`), yani metni
 * saklamak aynı bilginin ikinci, bayatlayan kopyası olurdu. Video *sayısı* da saklanmıyor:
 * sayfa boyutu bir üst sınır, "son 25 video" ile "kanalda 25 video var" aynı şey değil.
 *
 * Bu depo **içerik taşımaz**: video kimliği, başlık, adres yok. Yalnızca "bu kanalın son
 * videosu şu andı" bilgisi var. Bu yüzden bir oynatma yolu açmıyor (ADR-0001).
 *
 * ## Fail-closed değil, "fail-quiet"
 *
 * Okunamayan bir kayıt `null` döner: satır künyesiz kalır, liste düşmez. Yanlış bir zaman
 * yazmaktansa hiç yazmamak doğru — "2 gün önce" iddiası yanlışsa çocuk için anlamsız,
 * ebeveyn için yanıltıcı olurdu.
 */
class ChannelSnapshotStore(context: Context) {

    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** **Sıfırlama** (ticket 45): bu dosyadaki bütün kanal anları gider. */
    fun wipeForGood(): Boolean = prefs.edit().clear().commit()

    /** Son videonun yayın anı; hiç görülmediyse `null`. */
    fun lastVideoAt(channel: ChannelId): Instant? = instantOf(LAST_PREFIX + channel.value)

    /** Anlık görüntünün alındığı an — "ne kadar eski bir bilgi" sorusunun cevabı. */
    fun fetchedAt(channel: ChannelId): Instant? = instantOf(SEEN_PREFIX + channel.value)

    /**
     * Taze yanıttan gelen anlık görüntüyü yazar. [lastVideoAt] `null` olabilir: kanalda
     * tarihi bilinmeyen tek bir video varsa (canlı yayın) tarih uydurulmaz, ama "bu kanal
     * bugün görüldü" bilgisi yine değerlidir.
     */
    fun record(channel: ChannelId, lastVideoAt: Instant?, fetchedAt: Instant) {
        val editor = prefs.edit().putLong(SEEN_PREFIX + channel.value, fetchedAt.toEpochMilli())
        if (lastVideoAt == null) {
            editor.remove(LAST_PREFIX + channel.value)
        } else {
            editor.putLong(LAST_PREFIX + channel.value, lastVideoAt.toEpochMilli())
        }
        editor.commit()
    }

    /** Kanal allowlist'ten çıktığında kaydı da gider: izin yoksa künye de yok. */
    fun forget(channel: ChannelId) {
        prefs.edit()
            .remove(LAST_PREFIX + channel.value)
            .remove(SEEN_PREFIX + channel.value)
            .commit()
    }

    private fun instantOf(key: String): Instant? {
        if (!prefs.contains(key)) return null
        return runCatching { Instant.ofEpochMilli(prefs.getLong(key, 0L)) }.getOrNull()
    }

    private companion object {
        const val PREFS_FILE = "eytb_channel_snapshot"
        const val LAST_PREFIX = "last_"
        const val SEEN_PREFIX = "seen_"
    }
}
