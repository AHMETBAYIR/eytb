package dev.eytb.canary

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/**
 * Günlük extraction canary'si.
 *
 * Amacı: "upstream kırıldı mı?" sorusunu **kullanıcıdan önce** cevaplamak. Bu yüzden
 * yalnızca metadata'ya bakmaz — oynatılabilir bir medya URL'inin gerçekten bayt
 * döndürdüğünü doğrular. Herhangi bir adım başarısız olursa istisna fırlatır ve
 * süreç sıfır olmayan kodla çıkar; CI kırmızı olur.
 *
 * Kanıt ve gerekçe: `docs/research/extractor-spike.md`.
 */
internal object CanaryCheck {

    /** "Me at the zoo" — YouTube'un ilk yüklemesi (2005). Silinmesi/privatlanması neredeyse imkânsız. */
    const val SUBJECT_VIDEO_ID = "jNQXAC9IVRw"
    private const val SUBJECT_TITLE = "Me at the zoo"
    private const val SUBJECT_DURATION_S = 19L

    /** Haftalık ikinci kontrol: Blender'ın CC-BY filmi, DASH 2160p60 yolunu da egzersiz eder. */
    const val SECONDARY_VIDEO_ID = "aqz-KE-bpKQ"

    private const val PROBE_BYTES = 2048

    fun run(videoId: String = SUBJECT_VIDEO_ID): String {
        val downloader = HttpDownloader()
        NewPipe.init(downloader, Localization.fromLocale(Locale.US), ContentCountry("US"))

        val started = System.currentTimeMillis()
        val info = StreamInfo.getInfo("https://www.youtube.com/watch?v=$videoId")
        val extractMs = System.currentTimeMillis() - started

        // VISIONOS istemcisi DASH-only olduğu için muxed akış beklenmez;
        // getVideoStreams() bu yüzden 0 döner. Ses + video-only ayrı ayrı aranır.
        val audio = info.audioStreams
        val videoOnly = info.videoOnlyStreams
        check(audio.isNotEmpty()) { "$videoId: hiç ses akışı yok" }
        check(videoOnly.isNotEmpty()) { "$videoId: hiç video-only akış yok" }

        if (videoId == SUBJECT_VIDEO_ID) {
            check(info.name == SUBJECT_TITLE) { "başlık beklenenden farklı: ${info.name}" }
            check(info.duration == SUBJECT_DURATION_S) { "süre beklenenden farklı: ${info.duration}" }
        }

        val audioUrl = audio.first().content
        val videoUrl = videoOnly.first().content
        check(!audioUrl.contains("pot=")) { "ses URL'inde pot= var; PO token artık gerekiyor olabilir" }
        check(!videoUrl.contains("pot=")) { "video URL'inde pot= var; PO token artık gerekiyor olabilir" }

        val audioProbe = probe(audioUrl)
        val videoProbe = probe(videoUrl)

        return buildString {
            append("video=$videoId title=\"${info.name}\" duration=${info.duration}s ")
            append("extract=${extractMs}ms requests=${downloader.requests.get()} ")
            append("audio=${audio.size} videoOnly=${videoOnly.size} muxed=${info.videoStreams.size} ")
            append("audioProbe=$audioProbe videoProbe=$videoProbe pot=false")
        }
    }

    /** Medya URL'inden gerçekten bayt geldiğini doğrular: 206 + beklenen uzunluk. */
    private fun probe(url: String): String {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .GET()
            .build()

        val response = HttpClients.INSTANCE.send(request, HttpResponse.BodyHandlers.ofByteArray())
        val code = response.statusCode()
        val body = response.body().size
        check(code == 206 || code == 200) { "medya URL'i $code döndü" }
        check(body == PROBE_BYTES) { "medya gövdesi ${body}B, beklenen ${PROBE_BYTES}B" }
        return "$code/${PROBE_BYTES}B"
    }

    private object HttpClients {
        val INSTANCE: HttpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build()
    }

    /** Extractor'ın ağ ihtiyacını karşılayan minimal indirici. */
    private class HttpDownloader : Downloader() {

        val requests = AtomicInteger()

        override fun execute(request: Request): Response {
            requests.incrementAndGet()
            val builder = HttpRequest.newBuilder(URI.create(request.url()))
                .timeout(Duration.ofSeconds(30))

            request.headers()?.forEach { (name, values) ->
                values.forEach { value -> builder.header(name, value) }
            }

            when (request.httpMethod().uppercase(Locale.ROOT)) {
                "POST" -> builder.POST(
                    HttpRequest.BodyPublishers.ofByteArray(request.dataToSend() ?: ByteArray(0)),
                )
                "HEAD" -> builder.method("HEAD", HttpRequest.BodyPublishers.noBody())
                else -> builder.GET()
            }

            val response = try {
                HttpClients.INSTANCE.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException(e)
            }

            return Response(
                response.statusCode(),
                "",
                response.headers().map(),
                String(response.body(), Charsets.UTF_8),
                response.uri().toString(),
            )
        }
    }
}

/** Canary'yi çalıştırır ve sonucu süreç çıkış koduna çevirir. */
internal fun runCanaryAndExit(videoId: String) {
    try {
        println("check: ${CanaryCheck.run(videoId)}")
        println("RESULT: PASS")
    } catch (e: ReCaptchaException) {
        System.err.println("RESULT: FAIL — reCAPTCHA duvarı: ${e.message}")
        exitProcess(1)
    } catch (e: Throwable) {
        System.err.println("RESULT: FAIL — ${e::class.simpleName}: ${e.message}")
        e.printStackTrace()
        exitProcess(1)
    }
}
