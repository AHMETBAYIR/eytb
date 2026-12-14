package dev.eytb.download

import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.DenyReason
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * **İptal kapısı** — ADR-0001'in indirme ayağı.
 *
 * Test edilen tek cümle: *bir dosyanın var olması oynatılabilirlik kararının girdisi
 * değildir.* Karar, aynı `PolicyEngine`'den geçer; dosya silinmez, oynatma reddedilir.
 *
 * Buradaki `EngineHolder` üretimde "politika yazılınca yeni motor kurulur" mekanizmasının
 * test ikizidir: aynı `LocalPlaybackGate` örneği, motor değiştiği anda iptali görür.
 * `AllowList`'in snapshot olması (ticket-07 §5.1/3'te işaret edilen tazelik tuzağı) bu
 * yüzden kapıda kaybolmuyor.
 */
class LocalPlaybackGateTest {

    @TempDir
    lateinit var root: File

    private val izinli = ChannelId("UC4QobU6STFB0P71PMvOGN5A")
    private val video = VideoId("jNQXAC9IVRw")

    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    /** Defter paylaşılır: yeni motor kurmak tüketilmiş bütçeyi geri vermez. */
    private val ledger = BudgetLedger()

    private val window = Window(TimeOfDay(6, 0), TimeOfDay(23, 59))

    private fun engine(allowList: AllowList, budget: Minutes? = Minutes(120)): PolicyEngine =
        PolicyEngine(
            profile = Profile(
                id = ProfileId.DEFAULT,
                name = "Çocuk",
                position = 0,
                allowList = allowList,
                budget = budget,
                window = window,
            ),
            ledger = ledger,
            clock = TrustedClock.fresh(
                zone = zone,
                wallNow = { now.atZone(zone).toInstant() },
                elapsedNow = { Duration.ZERO },
            ),
        )

    /** Üretimdeki "politika yeniden kurulur" akışının test ikizi. */
    private class EngineHolder(var current: PolicyEngine)

    private fun libraryWithReadyFile(): LocalLibrary {
        val library = LocalLibrary(root)
        library.put(
            DownloadRecord(
                videoId = video,
                channelId = izinli,
                title = "Me at the zoo",
                durationSeconds = 19,
                quality = "720p avc1",
                bytes = 100,
                state = DownloadState.READY,
                tracks = listOf(
                    DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "${video.value}.mp4", 100),
                ),
                attempt = 1,
                createdAt = 1,
                completedAt = 2,
            ),
        )
        library.staging.final(video.value).writeBytes(ByteArray(100) { 1 })
        return library
    }

    private fun gate(holder: EngineHolder, library: LocalLibrary) =
        LocalPlaybackGate(engine = { holder.current }, library = library)

    @Test
    fun `allowlist'teki kanalin indirmesi oynatilir`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))

        val decision = gate(holder, library).decide(video)

        assertTrue(decision is LocalPlaybackDecision.Playable)
        assertEquals(Minutes(120), (decision as LocalPlaybackDecision.Playable).remaining)
        assertEquals(1, decision.files.size)
    }

    @Test
    fun `iki izli indirme birlesme ister tek izli istemez`() {
        // ADR-0010: N=1 → doğrudan, N>1 → `MergingMediaSource`. Karar kapının çıktısında:
        // oynatıcı dosya sayısına göre yol kurar, eski `MuxPath` alanına bakmaz.
        val library = LocalLibrary(root)
        library.put(
            DownloadRecord(
                videoId = video,
                channelId = izinli,
                title = "dvr",
                durationSeconds = 60,
                quality = "720p vp9",
                bytes = 220,
                state = DownloadState.READY,
                tracks = listOf(
                    DownloadTrack(TrackKind.VIDEO, TrackContainer.WEBM, "${video.value}.video.webm", 200),
                    DownloadTrack(TrackKind.AUDIO, TrackContainer.WEBM, "${video.value}.audio.webm", 20),
                ),
                attempt = 1,
                createdAt = 1,
                completedAt = 2,
            ),
        )
        library.staging.trackFile(video.value, TrackKind.VIDEO, TrackContainer.WEBM).writeBytes(ByteArray(200))
        library.staging.trackFile(video.value, TrackKind.AUDIO, TrackContainer.WEBM).writeBytes(ByteArray(20))
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))

        val playable = gate(holder, library).decide(video) as LocalPlaybackDecision.Playable

        assertTrue(playable.merge, "iki iz → birleştirilecek")
        assertEquals(listOf("${video.value}.video.webm", "${video.value}.audio.webm"), playable.files.map { it.name })
        assertEquals(2, playable.record.tracks.size)
        assertTrue(playable.files.all { it.length() > 0L })

        val single = gate(holder, libraryWithReadyFile()).decide(video) as LocalPlaybackDecision.Playable
        assertFalse(single.merge, "tek iz → doğrudan oynatılır")
    }

    @Test
    fun `kanal allowlist'ten cikarilinca ayni kapi aninda reddeder`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))
        val gate = gate(holder, library)

        assertTrue(gate.mayPlay(video), "başlangıçta oynatılabilir")

        // Ebeveyn kanalı kaldırdı: yeni motor, aynı kapı örneği.
        holder.current = engine(AllowList.EMPTY)

        val decision = gate.decide(video)

        assertTrue(decision is LocalPlaybackDecision.Refused)
        assertEquals(DenyReason.CHANNEL_NOT_ALLOWED, (decision as LocalPlaybackDecision.Refused).reason)
        assertFalse(gate.mayPlay(video))
        // Dosya **silinmedi**: silme bir yer politikasıdır, güvenlik kontrolü değil.
        assertTrue(library.staging.final(video.value).isFile)
    }

    @Test
    fun `kanal yeniden eklenirse dosya yeniden indirilmeden oynar`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList.EMPTY))
        val gate = gate(holder, library)

        assertFalse(gate.mayPlay(video))

        holder.current = engine(AllowList(setOf(izinli)))

        assertTrue(gate.mayPlay(video))
    }

    @Test
    fun `butce tukendiginde indirilmis icerik de oynatilamaz`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli)), budget = Minutes(1)))
        val gate = gate(holder, library)

        // 1 dakikayı izle: bütçe biter.
        val use = gate.recordWatch(video, elapsedMs = 60_000)

        assertEquals(Minutes(1), use.consumedToday)
        assertEquals(Minutes.ZERO, use.remaining)

        val decision = gate.decide(video)
        assertTrue(decision is LocalPlaybackDecision.Refused)
        assertEquals(DenyReason.BUDGET_EXHAUSTED, (decision as LocalPlaybackDecision.Refused).reason)
    }

    @Test
    fun `indirilmis izleme butceyi gercekten tuketir`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli)), budget = Minutes(10)))
        val gate = gate(holder, library)

        // 4 × 30 s = 2 dakika. Saniyeler biriktirilmezse sıfıra yuvarlanıp kaybolurdu.
        repeat(4) { gate.recordWatch(video, elapsedMs = 30_000) }

        val decision = gate.decide(video) as LocalPlaybackDecision.Playable
        assertEquals(Minutes(8), decision.remaining)
    }

    @Test
    fun `indirilmemis video icin kapi ret degil yokluk der`() {
        val library = LocalLibrary(root)
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))

        assertTrue(gate(holder, library).decide(video) is LocalPlaybackDecision.NotDownloaded)
    }

    @Test
    fun `yarim indirme oynatilamaz`() {
        val library = LocalLibrary(root)
        library.put(
            DownloadRecord(
                videoId = video,
                channelId = izinli,
                title = "t",
                durationSeconds = 19,
                quality = "720p",
                bytes = 10,
                state = DownloadState.DOWNLOADING,
                tracks = emptyList(),
                attempt = 1,
                createdAt = 1,
                completedAt = 0,
            ),
        )
        library.staging.part(video.value, TrackKind.VIDEO, 1).writeBytes(ByteArray(10))
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))

        val decision = gate(holder, library).decide(video)

        assertTrue(decision is LocalPlaybackDecision.Refused)
        assertEquals(DenyReason.UNDECIDABLE, (decision as LocalPlaybackDecision.Refused).reason)
    }

    @Test
    fun `kayit READY ama dosya yoksa fail closed`() {
        val library = LocalLibrary(root)
        library.put(
            DownloadRecord(
                videoId = video,
                channelId = izinli,
                title = "t",
                durationSeconds = 19,
                quality = "720p",
                bytes = 100,
                state = DownloadState.READY,
                tracks = listOf(
                    DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "${video.value}.mp4", 100),
                ),
                attempt = 1,
                createdAt = 1,
                completedAt = 2,
            ),
        )
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))

        val decision = gate(holder, library).decide(video)

        assertTrue(decision is LocalPlaybackDecision.Refused)
        assertEquals(DenyReason.UNDECIDABLE, (decision as LocalPlaybackDecision.Refused).reason)
    }

    @Test
    fun `butce yapilandirilmamissa indirme de oynatilmaz`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli)), budget = null))

        val decision = gate(holder, library).decide(video)

        assertEquals(
            DenyReason.NO_BUDGET_CONFIGURED,
            (decision as LocalPlaybackDecision.Refused).reason,
        )
    }

    @Test
    fun `program penceresi disinda indirme oynatilmaz`() {
        val library = libraryWithReadyFile()
        val gece = LocalDateTime.of(2026, 12, 14, 3, 0)
        val holder = EngineHolder(
            PolicyEngine(
                profile = Profile(
                    id = ProfileId.DEFAULT,
                    name = "Çocuk",
                    position = 0,
                    allowList = AllowList(setOf(izinli)),
                    budget = Minutes(120),
                    window = window,
                ),
                ledger = ledger,
                clock = TrustedClock.fresh(
                    zone = zone,
                    wallNow = { gece.atZone(zone).toInstant() },
                    elapsedNow = { Duration.ZERO },
                ),
            ),
        )

        val decision = gate(holder, library).decide(video)

        assertEquals(
            DenyReason.OUTSIDE_SCHEDULE,
            (decision as LocalPlaybackDecision.Refused).reason,
        )
    }

    @Test
    fun `iptal listesi yalnizca allowlist disina cikmis kayitlari gosterir`() {
        val library = libraryWithReadyFile()
        // İkinci bir indirme, izinli kanaldan olmayan bir kanala ait.
        library.put(
            DownloadRecord(
                videoId = VideoId("diger"),
                channelId = ChannelId("baska-kanal"),
                title = "diğer",
                durationSeconds = 5,
                quality = "480p",
                bytes = 10,
                state = DownloadState.READY,
                tracks = listOf(
                    DownloadTrack(TrackKind.VIDEO, TrackContainer.MP4, "diger.mp4", 10),
                ),
                attempt = 1,
                createdAt = 1,
                completedAt = 2,
            ),
        )
        library.staging.final("diger").writeBytes(ByteArray(10))
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))
        val gate = gate(holder, library)

        val revoked = gate.revoked()

        assertEquals(listOf(VideoId("diger")), revoked.map { it.videoId })
        // Kaydı olmayan bir video "iptal" listesine girmez: iptal, var olan dosyanın hâli.
        assertTrue(gate.decide(VideoId("yok")) is LocalPlaybackDecision.NotDownloaded)
    }

    @Test
    fun `indirme surerken kanal kaldirildiysa channelRevoked true doner`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))
        val gate = gate(holder, library)

        assertFalse(gate.channelRevoked(izinli))

        holder.current = engine(AllowList.EMPTY)

        assertTrue(gate.channelRevoked(izinli))
    }

    @Test
    fun `butce bitmesi indirmeyi iptal etmez sadece oynatmayi reddeder`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli)), budget = Minutes(1)))
        val gate = gate(holder, library)
        gate.recordWatch(video, elapsedMs = 60_000)

        // Kanal hâlâ izinli: süren bir indirme durdurulmaz (araştırma, Açık soru 6).
        assertFalse(gate.channelRevoked(izinli))
        // Ama oynatma reddedilir.
        assertFalse(gate.mayPlay(video))
    }

    @Test
    fun `sifir veya negatif izleme suresi deftere yazilmaz`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))
        val gate = gate(holder, library)

        assertEquals(Minutes.ZERO, gate.recordWatch(video, elapsedMs = 0).consumedToday)
        assertEquals(Minutes.ZERO, gate.recordWatch(video, elapsedMs = -5).consumedToday)
        assertEquals(Minutes(120), (gate.decide(video) as LocalPlaybackDecision.Playable).remaining)
    }

    @Test
    fun `diskteki dosya silinirse kapi bunu gorur`() {
        val library = libraryWithReadyFile()
        val holder = EngineHolder(engine(AllowList(setOf(izinli))))
        val gate = gate(holder, library)
        assertTrue(gate.mayPlay(video))

        File(root, "${video.value}.mp4").delete()

        assertFalse(gate.mayPlay(video))
    }
}
