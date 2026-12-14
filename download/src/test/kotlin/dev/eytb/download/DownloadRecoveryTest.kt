package dev.eytb.download

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Açılış kurtarması — süreç ölümünden kalan satırların kaderi.
 *
 * İddia tek cümle: **asılı satır kalmaz, ve yarım dosya ya sürdürülür ya süpürülür**.
 * İkisi aynı anda olmaz: "devam edilemez" denen bir satırın yanında `.part` bırakmak,
 * sahibi olmayan çöp üretmek olurdu (denetim `downloads.md` #3).
 */
class DownloadRecoveryTest {

    private fun record(
        state: DownloadState,
        tracks: List<DownloadTrack> = emptyList(),
        error: String? = null,
    ) = DownloadRecord(
        videoId = VideoId("vid1"),
        channelId = ChannelId("UC4QobU6STFB0P71PMvOGN5A"),
        title = "başlık",
        durationSeconds = 19,
        quality = "720p avc1",
        bytes = 0,
        state = state,
        tracks = tracks,
        attempt = 1,
        createdAt = 1L,
        completedAt = 0L,
        error = error,
    )

    @Test
    fun `indirilirken olen satir kurtarilabilir hataya doner ve yarim dosya korunur`() {
        val plan = DownloadRecovery.plan(record(DownloadState.DOWNLOADING), hasResumablePart = true, now = 42L)

        assertEquals(DownloadState.FAILED, plan!!.record.state)
        assertEquals(DownloadRecovery.INTERRUPTED_ERROR, plan.record.error)
        assertEquals(42L, plan.record.completedAt)
        assertTrue(plan.keepParts, "yarım dosya varsa sürdürülür")
        // Kayıt `FAILED` olunca arayüzde "Yeniden dene" çıkıyor (`:app/DownloadRow.canStart`);
        // eşlemeyi buradan sınamak `:app`'e bağımlılık olurdu, sınıf seviyesi yeter.
    }

    @Test
    fun `yarim dosya yoksa parcalar supurulur`() {
        val plan = DownloadRecovery.plan(record(DownloadState.DOWNLOADING), hasResumablePart = false, now = 42L)

        assertEquals(DownloadState.FAILED, plan!!.record.state)
        assertFalse(plan.keepParts, "sürdürülecek dosya yoksa geriye `.part` kalmamalı")
    }

    @Test
    fun `birlesme sirasinda olen eski satir yeniden denenebilir`() {
        val plan = DownloadRecovery.plan(
            record(DownloadState.MUXING),
            hasResumablePart = true,
            now = 42L,
        )!!

        assertEquals(DownloadState.FAILED, plan.record.state)
        assertTrue(plan.record.tracks.isEmpty(), "yarım iz demeti oynatılabilir yol sayılmamalı")
        assertTrue(plan.keepParts, "iki iz de tamamsa yeniden deneme kaldığı yerden sürmeli (416 doğrulaması)")
    }

    @Test
    fun `kuyruktaki satir dokunulmaz`() {
        // Kuyruk meşru bir bekleme: kullanıcı iptali ya da FGS zaman aşımı oraya düşürüyor
        // ve `.part` "Devam et" için duruyor. Onu `FAILED` yapmak, iptal edilmiş bir işi
        // hata gibi göstermek olurdu.
        assertNull(DownloadRecovery.plan(record(DownloadState.QUEUED), hasResumablePart = true, now = 42L))
    }

    @Test
    fun `terminal satir dokunulmaz`() {
        val tracks = listOf(DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "vid1.video.mp4", 1))
        assertNull(DownloadRecovery.plan(record(DownloadState.READY, tracks), false, 42L))
        assertNull(DownloadRecovery.plan(record(DownloadState.PAIRED, tracks), false, 42L))
    }

    @Test
    fun `var olan hata korunur`() {
        // Kendi hatası olan satırı "kesintiye uğradı" ile ezmek, gerçek nedeni silmek olurdu.
        assertNull(
            DownloadRecovery.plan(
                record(DownloadState.FAILED, error = "HTTP_PERMANENT: HTTP 404"),
                hasResumablePart = false,
                now = 42L,
            ),
        )
    }
}
