package dev.eytb.canary

import dev.eytb.data.NewPipeContentSource
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.GatedContentSource
import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Schedule
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Günlük entegrasyon canary'si.
 *
 * Ham extractor'ı değil, **ürünün gerçek yolunu** test eder: `GatedContentSource` →
 * `NewPipeContentSource` → extractor. Böylece extractor kırılması kadar, kapının
 * kendisi veya arayüz uyumsuzluğu da yakalanır.
 *
 * Denetledikleri:
 * 1. Kanal çözme (`@handle` → `UC…`)
 * 2. Allowlist'teki kanalın videosu için **oynatılabilir adres** (gerçekten bayt döner)
 * 3. Oynatılabilir **DASH manifesti**: ses ve video için üretilen MPD ayrıştırılıyor,
 *    `SegmentBase`/`Initialization` aralıkları DTO ile karşılaştırılıyor ve Media3'ün
 *    yürüyeceği yol (sidx → init → ilk medya segmenti) gerçek Range istekleriyle yürünüyor
 *    (`DashManifestProbe`)
 * 4. Allowlist dışı kanalın videosu için **ret** — kapı gerçek yolda çalışıyor mu
 * 5. Kanal akışı (imleç sayfalaması)
 *
 * Herhangi bir adım başarısız olursa istisna fırlar, süreç sıfır olmayan kodla çıkar.
 * Kanıt: `docs/research/extractor-spike.md`, `docs/research/ticket-05-channels.md`.
 */
internal object CanaryCheck {

    /** "Me at the zoo" — YouTube'un ilk yüklemesi (2005). Silinmesi/privatlanması neredeyse imkânsız. */
    const val SUBJECT_VIDEO_ID = "jNQXAC9IVRw"
    private const val SUBJECT_TITLE = "Me at the zoo"
    private const val SUBJECT_CHANNEL_HANDLE = "@jawed"

    /** Başka bir kanalın videosu: kapının **ret** vereceğini kanıtlamak için. */
    const val OTHER_CHANNEL_VIDEO_ID = "aqz-KE-bpKQ"

    private const val PROBE_BYTES = 2048

    fun run(): String {
        val fetcher = JvmHttpFetcher()
        val source = NewPipeContentSource(fetcher)

        // 1) Kanal çözme
        val jawed = source.resolveChannel(SUBJECT_CHANNEL_HANDLE)
            ?: throw IllegalStateException("$SUBJECT_CHANNEL_HANDLE çözülemedi")
        check(jawed.channelId.value.startsWith("UC")) {
            "kanal kimliği UC… değil: ${jawed.channelId.value}"
        }

        // Kapı: yalnızca jawed'ın kanalı izinli, her gün açık bir pencere, bol bütçe.
        val engine = PolicyEngine(
            allowList = AllowList(setOf(jawed.channelId)),
            schedule = Schedule.everyDay(0, 0, 23, 59),
            budget = Minutes(600),
            ledger = BudgetLedger(),
            clock = TrustedClock.fresh(
                zone = java.time.ZoneId.of("UTC"),
                wallNow = { java.time.Instant.now() },
                // JVM: canary için doğru; Android'de SystemClock.elapsedRealtime() verilir.
                elapsedNow = { Duration.ofNanos(System.nanoTime()) },
            ),
        )
        val gated = GatedContentSource(source, engine)

        // 2) İzinli video: oynatılabilir adres + gerçekten bayt
        val streams = gated.streams(VideoId(SUBJECT_VIDEO_ID))
        check(streams.title == SUBJECT_TITLE) { "başlık beklenenden farklı: ${streams.title}" }
        check(!streams.audioUrl.contains("pot=")) { "ses URL'inde pot= var; PO token gerekiyor olabilir" }
        val audioProbe = probe(streams.audioUrl)
        val videoProbe = probe(streams.videoUrl)

        // 2b) Oynatmanın ön koşulu: Media3'ün tüketebileceği manifest.
        // Yalnızca "MPD boş değil" demiyoruz: manifesti ayrıştırıp Media3'ün yürüyeceği
        // yolu (sidx → init → ilk segment) kendimiz yürüyoruz.
        val audioManifest =
            DashManifestProbe.verify("audio", streams.audioDashManifest, streams.audio)
        val videoManifest =
            DashManifestProbe.verify("video", streams.videoDashManifest, streams.video)

        // 3) Allowlist dışı kanal: kapı gerçek yolda ret veriyor mu
        val denied = runCatching { gated.streams(VideoId(OTHER_CHANNEL_VIDEO_ID)) }
        check(denied.exceptionOrNull() is ContentDenied) {
            "allowlist dışı video reddedilmedi: ${denied.exceptionOrNull() ?: "izin verildi"}"
        }

        // 4) Kanal akışı ve imleç
        val page = gated.channelUploads(jawed.channelId)
        check(page.items.isNotEmpty()) { "kanal akışı boş" }

        return buildString {
            append("channel=${jawed.channelId.value} name=\"${jawed.name}\" ")
            append("video=${streams.videoId.value} title=\"${streams.title}\" ")
            append("audioProbe=$audioProbe videoProbe=$videoProbe ")
            append("$audioManifest $videoManifest ")
            append("feedItems=${page.items.size} hasNext=${page.next != null} ")
            append("denied=${(denied.exceptionOrNull() as ContentDenied).reason} ")
            append("requests=${fetcher.requests.get()} pot=false")
        }
    }

    /** Medya URL'inden gerçekten bayt geldiğini doğrular: 2xx + beklenen uzunluk. */
    private fun probe(url: String): String {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .GET()
            .build()

        val response = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build()
            .send(request, HttpResponse.BodyHandlers.ofByteArray())

        val code = response.statusCode()
        val bytes = response.body().size
        check(code == 206 || code == 200) { "medya URL'i $code döndü" }
        check(bytes == PROBE_BYTES) { "medya gövdesi ${bytes}B, beklenen ${PROBE_BYTES}B" }
        return "$code/${PROBE_BYTES}B"
    }
}
