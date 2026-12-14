/*
 * Kaynak: Flow (GPL-3.0), data/model/ContentDeduplication.kt:3-16 ve
 * data/paging/FeedTabPagingSource.kt:55,78 (sayfa birleştirmesi tekrarları ayıklar).
 * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.ui.flow.ui.screens.channel

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Kanal sekmesinde sayfa birleştirmesi — "aynı video iki kez" arızasının kilidi.
 *
 * YouTube imleci sayfa sınırında örtüşük öğe döndürüyor. Tekrar yalnız çirkin değil:
 * `LazyVerticalGrid` satırları `videoId` ile anahtarlıyor, aynı anahtar iki kez verilince
 * çalışma zamanı hatası alınıyor. Kural saf fonksiyonda duruyor ki emülatörsüz test edilsin.
 */
class ChannelVideoMergeTest {

    private fun video(id: String) =
        VideoSummary(
            videoId = VideoId(id),
            channelId = ChannelId("UCkanal"),
            title = "video $id",
            durationSeconds = 60,
            thumbnailUrl = null,
            isShort = null,
        )

    @Test
    fun `kanal birlestirmesi tekrarlari ayiklar`() {
        val firstPage = listOf(video("a"), video("b"), video("c"))
        // İkinci sayfa birinci sayfanın sonundaki videoyu **tekrar** getiriyor (imleç kaydı).
        val secondPage = listOf(video("c"), video("d"))

        val merged = ChannelVideoMerge.append(firstPage, secondPage)

        assertEquals(listOf("a", "b", "c", "d"), merged.map { it.videoId.value })
    }

    @Test
    fun `ilk gelen satir korunur`() {
        // Aynı kimlik iki kez: **ilk** satır kazanır (ikinci bir sıralama/yer değiştirme yok).
        val firstPage = listOf(video("a").copy(title = "ilk"))
        val secondPage = listOf(video("a").copy(title = "ikinci"), video("b"))

        val merged = ChannelVideoMerge.append(firstPage, secondPage)

        assertEquals(listOf("a", "b"), merged.map { it.videoId.value })
        assertEquals("ilk", merged.first().title)
    }
}
