package dev.eytb.gate

import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import dev.eytb.policy.Window
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **Liste bir izin birimi değildir** (ADR-0007).
 *
 * Bu sınıf, kanal sayfasının "Oynatma listeleri" sekmesinin kapıdan geçen iki yeni yüzeyini
 * kilitliyor: [ContentSource.channelPlaylists] (kanalın kendi listeleri) ve
 * [ContentSource.playlistItems] (listenin içi). Değişmez tek: allowlist'te olmayan kanalın
 * videosu **hiçbir** yoldan görünmez — listede satır olarak bile.
 */
class PlaylistGateTest {

    private val izinli = ChannelId("kanal-izinli")
    private val yabanci = ChannelId("kanal-yabanci")
    private val zone: ZoneId = ZoneId.of("Europe/Istanbul")
    private val now: LocalDateTime = LocalDateTime.of(2026, 12, 14, 12, 0)

    private fun motor(allowList: AllowList = AllowList(setOf(izinli))): PolicyEngine {
        val clock = TrustedClock.fresh(
            zone = zone,
            wallNow = { now.atZone(zone).toInstant() },
            elapsedNow = { Duration.ZERO },
        )
        return PolicyEngine(
            profile = Profile(
                id = ProfileId.DEFAULT,
                name = "Çocuk",
                position = 0,
                allowList = allowList,
                budget = Minutes(120),
                window = Window(TimeOfDay(6, 0), TimeOfDay(23, 59)),
            ),
            ledger = BudgetLedger(),
            clock = clock,
        )
    }

    private fun summary(channel: ChannelId, id: String) = VideoSummary(
        videoId = VideoId(id),
        channelId = channel,
        title = "başlık $id",
        durationSeconds = 60,
        thumbnailUrl = null,
        isShort = null,
    )

    @Test
    fun `allowlist disi kanalin listeleri icin kaynaga hic gidilmez`() {
        val kaynak = RecordingSource().apply {
            playlists = listOf(ChannelPlaylist("PL1", "Liste", 3))
        }
        val kapi = GatedContentSource(kaynak, motor())

        assertEquals(emptyList<ChannelPlaylist>(), kapi.channelPlaylists(yabanci))
        assertEquals(0, kaynak.calls, "allowlist dışı kanalın listeleri için ağ isteği bile olmamalı")
    }

    @Test
    fun `liste icindeki yabanci kanal videosu sessizce gizlenir`() {
        val kaynak = RecordingSource().apply {
            items = listOf(
                summary(izinli, "a"),
                summary(yabanci, "b"),
                summary(izinli, "c"),
            )
        }
        val makbuzlar = mutableListOf<PlaylistFilterReceipt>()
        val kapi = GatedContentSource(
            delegate = kaynak,
            engine = motor(),
            playlistFilter = PlaylistFilterSink { makbuzlar += it },
        )

        val gorunen = kapi.playlistItems("PL1")

        // Sessiz gizleme: kalanlar sırasıyla gelir, "kullanılamıyor" satırı **yoktur**.
        assertEquals(listOf(VideoId("a"), VideoId("c")), gorunen.map { it.videoId })
        // Makbuz, süzgecin gerçekten çalıştığının kanıtı (cihaz doğrulaması bu satıra bakıyor).
        assertEquals(
            listOf(PlaylistFilterReceipt(playlistId = "PL1", total = 3, kept = 2)),
            makbuzlar,
        )
        assertTrue(makbuzlar.single().filtered)
    }

    @Test
    fun `bos liste cokme degil bos sonuc`() {
        val kaynak = RecordingSource().apply { items = emptyList() }
        val makbuzlar = mutableListOf<PlaylistFilterReceipt>()
        val kapi = GatedContentSource(
            delegate = kaynak,
            engine = motor(),
            playlistFilter = PlaylistFilterSink { makbuzlar += it },
        )

        assertEquals(emptyList<VideoSummary>(), kapi.playlistItems("PL-bos"))
        assertEquals(PlaylistFilterReceipt("PL-bos", total = 0, kept = 0), makbuzlar.single())
        assertFalse(makbuzlar.single().filtered, "boş listede süzülen öğe yok")
    }

    @Test
    fun `tum ogeler yabanciysa liste bos doner`() {
        val kaynak = RecordingSource().apply {
            items = listOf(summary(yabanci, "b"), summary(ChannelId("kanal-ucuncu"), "d"))
        }
        val kapi = GatedContentSource(kaynak, motor())

        assertEquals(emptyList<VideoSummary>(), kapi.playlistItems("PL2"))
    }

    @Test
    fun `allowlist bosalinca liste de bosalir`() {
        // ADR-0007: kanal allowlist'ten çıkarsa o kanalın listeleri de, içindeki videoları da
        // **anında** düşer. Motor her kararda yeniden okunduğu için aynı kapı örneği yeter.
        val kaynak = RecordingSource().apply {
            playlists = listOf(ChannelPlaylist("PL1", "Liste", 1))
            items = listOf(summary(izinli, "a"))
        }
        var allow = AllowList(setOf(izinli))
        val kapi = GatedContentSource(delegate = kaynak, engineProvider = { motor(allow) })

        assertEquals(1, kapi.channelPlaylists(izinli).size)

        allow = AllowList.EMPTY

        assertEquals(emptyList<ChannelPlaylist>(), kapi.channelPlaylists(izinli))
        assertEquals(emptyList<VideoSummary>(), kapi.playlistItems("PL1"))
    }

    @Test
    fun `allowlist disi kanalin hakkinda kunyesi verilmez`() {
        val kaynak = RecordingSource().apply {
            details = ChannelDetails(yabanci, "yabancı", "açıklama")
        }
        val kapi = GatedContentSource(kaynak, motor())

        assertNull(kapi.channelDetails(yabanci))
        assertEquals(0, kaynak.calls)
    }

    @Test
    fun `kaydedilmis liste acildiginda yabanci kanal videolari gorunmez`() {
        // Ticket 36 ek kapsamı: `Listeler` sekmesinden açılan **kayıtlı** kanal listesi de
        // aynı yoldan geçiyor (`playlistItems`). Kaydetmek bir izin değil (ADR-0007), o
        // yüzden süzgeç yine kanal bazında: yabancı öğe arayüze **hiç** ulaşmıyor.
        val kaynak = RecordingSource().apply {
            items = listOf(
                summary(izinli, "a"),
                summary(yabanci, "b"),
                summary(izinli, "c"),
                summary(ChannelId("kanal-ucuncu"), "d"),
            )
        }
        val kapi = GatedContentSource(kaynak, motor())
        // Kayıt defteri satırı: liste kimliği + kaynak kanal. Kapı bu satırı **görmez** —
        // yani kayıt süzgeci gevşetmiyor.
        val saved = "PL-kayitli"

        val gorunen = kapi.playlistItems(saved)

        assertEquals(listOf(VideoId("a"), VideoId("c")), gorunen.map { it.videoId })
    }

    @Test
    fun `liste kimligi kaynaga aynen gecer`() {
        // Kimlik bir **tercih** değil, hedef: kapı onu değiştirmeden iletir; karar öğe
        // bazında (kanal allowlist) verilir.
        val kaynak = RecordingSource()
        val kapi = GatedContentSource(kaynak, motor())

        kapi.playlistItems("PL-kimlik")

        assertEquals(listOf("PL-kimlik"), kaynak.requestedPlaylists)
    }

    /** Çağrıları sayan sahte kaynak: "kaynağa hiç gidilmedi" iddiasını kanıtlar. */
    private class RecordingSource : ContentSource {
        var calls = 0
        var playlists: List<ChannelPlaylist> = emptyList()
        var items: List<VideoSummary> = emptyList()
        var details: ChannelDetails? = null
        val requestedPlaylists = mutableListOf<String>()

        override fun channelUploads(channel: ChannelId, cursor: UploadsCursor?): UploadsPage {
            calls++
            return UploadsPage(emptyList(), next = null)
        }

        override fun latestUploads(channel: ChannelId, max: Int): List<VideoSummary> {
            calls++
            return emptyList()
        }

        override fun streams(video: VideoId, option: String?): VideoStreams {
            calls++
            throw IllegalStateException("bu testte oynatma yok")
        }

        override fun related(video: VideoId): List<VideoSummary> {
            calls++
            return emptyList()
        }

        override fun channelPlaylists(channel: ChannelId): List<ChannelPlaylist> {
            calls++
            return playlists
        }

        override fun playlistItems(playlistId: String): List<VideoSummary> {
            calls++
            requestedPlaylists += playlistId
            return items
        }

        override fun channelDetails(channel: ChannelId): ChannelDetails? {
            calls++
            return details
        }

        override fun resolveChannel(handleOrUrl: String): ChannelSummary? = null

        override fun searchChannels(query: String): List<ChannelSummary> = emptyList()
    }
}
