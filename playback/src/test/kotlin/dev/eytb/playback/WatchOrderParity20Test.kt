package dev.eytb.playback

import dev.eytb.policy.AllowList
import dev.eytb.policy.ChannelId
import dev.eytb.policy.ProfileId
import dev.eytb.policy.VideoId
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Parite #20 — **sıralamanın ikinci anahtarı**.
 *
 * `updatedAtMs` tek başına kararsızdı: aynı turda yazılan satırlar aynı milisaniyeye düşüyor ve
 * tek anahtarlı sıralama eşitlikte **giriş sırasını** koruyor. Tablo sayfası (keyset, `video_id
 * ASC`) ile bellek içi liste farklı sıra üretebildiği için şerit/geçmiş yeniden çizimde yer
 * değiştirebiliyordu. İkinci anahtar `videoId` artan; test iki girdi sırasının **aynı** çıktıyı
 * vermesini ölçüyor.
 */
class WatchOrderParity20Test {

    private val kanal = ChannelId("UCkanal")
    private val izinli = AllowList(setOf(kanal))

    private fun row(
        video: String,
        updatedAtMs: Long,
        positionMs: Long = 30_000L,
        durationMs: Long = 300_000L,
    ) = WatchRow(
        profile = ProfileId.DEFAULT,
        video = VideoId(video),
        channel = kanal,
        title = "video $video",
        durationMs = durationMs,
        positionMs = positionMs,
        updatedAtMs = updatedAtMs,
    )

    // Aynı zaman damgası: tek anahtarla sıra girdi sırasına bağlı kalırdı.
    private val a = row("a-video", updatedAtMs = 1_000L)
    private val b = row("b-video", updatedAtMs = 1_000L)
    private val c = row("c-video", updatedAtMs = 2_000L)

    @Test
    fun `siralama ikinci anahtarla kararli`() {
        val ileri = continueWatching(listOf(a, b, c), izinli)
        val geri = continueWatching(listOf(b, a, c), izinli)

        // En yeni önce, eşit zamanda videoId artan: her iki girdi sırası aynı sonucu verir.
        assertEquals(listOf("c-video", "a-video", "b-video"), ileri.map { it.video.value })
        assertEquals(ileri, geri)
    }

    @Test
    fun `gecmis bolumleri de ayni ikinci anahtari kullanir`() {
        // Bölümler ayrık kalsın diye biri bitmiş: `past` tarafında da sıra kararlı olmalı.
        val bitmis1 = row("a-video", updatedAtMs = 1_000L, positionMs = 300_000L)
        val bitmis2 = row("z-video", updatedAtMs = 1_000L, positionMs = 300_000L)
        val ileri = historySections(listOf(bitmis2, bitmis1), izinli)
        val geri = historySections(listOf(bitmis1, bitmis2), izinli)

        assertEquals(listOf("a-video", "z-video"), ileri.past.map { it.video.value })
        assertEquals(ileri, geri)
    }
}
