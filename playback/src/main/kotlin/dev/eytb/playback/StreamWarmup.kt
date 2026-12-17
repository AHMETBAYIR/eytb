package dev.eytb.playback

import dev.eytb.gate.NsigUrls
import dev.eytb.gate.VideoStreams
import java.net.HttpURLConnection
import java.net.URL

/**
 * **Açılışta ilk baytı ısıtma** (2026-12-17, ürün sahibi "video önce oynasın").
 *
 * Ölçüm: taze `googlevideo` adresleri ilk istekte 403 dönebiliyor, aynı adres birkaç saniye
 * sonra 206 veriyor (ısınma — ADR-0016 ek). Oynatıcı ilk isteği **oynatma başladıktan sonra**
 * attığı için çocuk 2,5 sn+ boş ekran bekliyordu. Burada **kaynak çözümlemesi biter bitmez**
 * (ExoPlayer hazırlanırken, paralelde) 2 KB'lık bir `Range` isteği atılır: DNS/TLS bağlantısı
 * kurulur ve ısınma tetiklenir; oynatıcının isteği geldiğinde host ısınmış olur.
 *
 * Atılan istek **oynatmayı etkilemez**: sonuç yalnız loglanır, hata yutulur, iptal yoktur.
 * Hedef seçimi saf ([target], JVM testli): HLS'te seçilen varyantın ilk segmenti
 * (prefetch metninden, `n` çözülmüş adresle), progressive'te dosyanın başı, DASH'ta video
 * parçasının başı. Canlı ve SABR (POST akışı) için ısıtma yapılmaz.
 */
internal object StreamWarmup {
    const val RANGE: String = "bytes=0-2047"
    const val CONNECT_TIMEOUT_MS: Int = 3_000
    const val READ_TIMEOUT_MS: Int = 3_000

    data class Target(val url: String, val label: String)

    fun target(streams: VideoStreams): Target? {
        if (streams.isLive) return null
        // SABR POST ile akar (GET ısıtması anlamsız); ısınma gerekmez.
        if (streams.sabr != null) return null
        if (streams.hlsUrl != null) {
            val playlist = streams.hlsPrefetchedPlaylists.values.firstOrNull() ?: return null
            val segment =
                playlist.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http") }
                    ?: return null
            return Target(NsigUrls.rewrite(segment, streams.hlsNsig), "hls-segment")
        }
        streams.progressiveUrl?.takeIf { it.isNotBlank() }?.let {
            return Target(it, "progressive")
        }
        streams.video.url.takeIf { it.isNotBlank() }?.let { return Target(it, "dash-video") }
        return null
    }

    /** **Engelleyici değildir**: çağıran arka planda çağırır. Yalnız durum metni döner (URL yok). */
    fun warm(target: Target, userAgent: String): String {
        val connection =
            runCatching { URL(target.url).openConnection() as? HttpURLConnection }.getOrNull()
                ?: return "hata=baglanti"
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Range", RANGE)
            connection.setRequestProperty(
                "Accept-Encoding",
                PlaybackHttpDefaults.ACCEPT_ENCODING_IDENTITY,
            )
            connection.connect()
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            stream?.use { it.read(ByteArray(256)) }
            "http=$code"
        } catch (e: Exception) {
            "hata=${e.javaClass.simpleName}"
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}
