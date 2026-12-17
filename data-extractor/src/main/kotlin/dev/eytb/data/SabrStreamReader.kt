@file:Suppress("ArrayInDataClass")

package dev.eytb.data

import dev.eytb.gate.SabrStreams
import java.io.IOException
import java.util.Base64

/**
 * **Tek itag'in SABR bayt akışı** — saf çekirdek, Android/Media3 yok.
 *
 * `web_embedded` yedeğinin adaptif VP9/Opus çifti SABR/UMP üzerinden gelir: istek başına
 * `VideoPlaybackAbrRequest` POST'lanır, yanıttaki `MEDIA_HEADER` + `MEDIA` parçaları
 * headerId → itag eşlemesiyle ayrılır ve WebM başlatma segmenti + kümeler sırayla
 * birleştirilir (REPORT §4). Bu sınıf **tek bir itag** için akışı üretir; ses ve video
 * ayrı okuyuculardır (`SabrDataSource` her biri için bir tane açar).
 *
 * Davranış:
 * - İlk istek `playerTimeMs=0`, `videoItags=[videoItag]`, `audioItags=[audioItag]`,
 *   `selectedFormatIds` boş, çerez yok.
 * - Sonraki istekler `selectedFormatItags` (init'i görülmüş formatlar) + `playbackCookie`
 *   (önceki `NextRequestPolicy` alan 7) taşır; `playerTimeMs` kendi itag'inin son medya
 *   başlığındaki `startMs + durationMs` değerinden türetilir.
 * - `SabrRedirect` adresi günceller ve **bir kez** yeniden dener.
 * - `SabrError` / `ReloadPlayerResponse` / HTTP hatası: URL taşımayan, temizlenmiş
 *   `IOException` fırlatır.
 * - `StreamProtectionStatus.status == 3` (attestation required, tokens-free'de 60 s):
 *   aynı yanıtta medya varsa önce onu sunar, sonra `IOException("sabr: attestation required")`
 *   fırlatır. ExoPlayer bunu oynatma hatasına çevirir; mevcut hata/yedek akışı devreye girer.
 * - İlerleme yoksa (`selected` sonrası medya yok ve çerez değişmedi) sonsuz döngü kurmaz:
 *   bu itag'ten **hiç medya sunulmadıysa** `IOException("sabr: no media")` fırlatır (sunucu
 *   reddi — 2026-12-16 ölçümü: bazı videolarda her itag için yalnız `SABR_CONTEXT_UPDATE` +
 *   `SNACKBAR_MESSAGE` + boş çerez gelir; sessiz EOF oynatıcıda "konteyner çözülemedi"
 *   oluyordu), medya sunulduysa akış sonu (EOF) döner.
 */
class SabrStreamReader(
    private val client: SabrClient,
    private val streams: SabrStreams,
    /** Bu okuyucunun üreteceği tek format (video veya ses itag'i). */
    private val itag: Int,
    private val maxConsecutiveEmpty: Int = 4,
    private val onDebug: ((String) -> Unit)? = null,
) {
    private val configBytes: ByteArray? = decodeBase64(streams.ustreamerConfigB64)

    private var url: String = streams.url
    private var cookie: ByteArray? = null
    private val initializedItags = LinkedHashSet<Int>()
    private val headersByHeaderId = LinkedHashMap<Int, MediaHeader>()
    private var playerTimeMs = 0L
    private var requestCount = 0
    private var responsesHandled = 0
    private var consecutiveEmpty = 0
    private var eof = false
    /** Bu itag için hiç medya sunuldu mu? Sunulmadıysa "ilerleme yok" akış sonu değil, **reddir**. */
    private var deliveredAny = false
    private var failure: IOException? = null

    private val chunks = ArrayDeque<ByteArray>()
    private var current: ByteArray? = null
    private var currentPos = 0
    private var skipRemaining = 0L

    /**
     * Durumu sıfırlar. [position] > 0 ise baştaki baytlar atlanır (eski bayt-tabanlı seek);
     * [startTimeMs] > 0 ise ilk UMP isteği `playerTimeMs = startTimeMs` ile gider — sunucu
     * medyayı doğrudan o andan verir (zaman tabanlı SABR seek, 2026-12-17).
     */
    fun open(position: Long = 0L, startTimeMs: Long = 0L) {
        url = streams.url
        cookie = null
        initializedItags.clear()
        headersByHeaderId.clear()
        playerTimeMs = startTimeMs.coerceAtLeast(0L)
        requestCount = 0
        responsesHandled = 0
        consecutiveEmpty = 0
        eof = false
        deliveredAny = false
        failure = null
        chunks.clear()
        current = null
        currentPos = 0
        skipRemaining = position.coerceAtLeast(0L)
    }

    /**
     * Akıştan bayt okur. `-1` = akış sonu (Media3 `C.RESULT_END_OF_INPUT`).
     * Fetches the next UMP response when the buffered media is drained.
     */
    fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            val served = serve(buffer, offset, length)
            if (served > 0) return served
            failure?.let { throw it }
            if (eof) return -1
            fetchOnce()
        }
    }

    fun close() {
        chunks.clear()
        current = null
        currentPos = 0
    }

    private fun serve(buffer: ByteArray, offset: Int, length: Int): Int {
        while (true) {
            val chunk = current
            if (chunk != null && currentPos < chunk.size) {
                if (skipRemaining > 0) {
                    val drop = minOf(skipRemaining, (chunk.size - currentPos).toLong()).toInt()
                    currentPos += drop
                    skipRemaining -= drop
                    if (currentPos >= chunk.size) {
                        current = null
                        currentPos = 0
                    }
                    continue
                }
                val count = minOf(length, chunk.size - currentPos)
                System.arraycopy(chunk, currentPos, buffer, offset, count)
                currentPos += count
                if (currentPos >= chunk.size) {
                    current = null
                    currentPos = 0
                }
                return count
            }
            if (chunks.isEmpty()) return 0
            current = chunks.removeFirst()
            currentPos = 0
        }
    }

    private fun fetchOnce() {
        if (configBytes == null || configBytes.isEmpty()) {
            throw IOException("sabr: invalid ustreamer config")
        }
        var redirectsThisCall = 0
        while (true) {
            val request = buildRequest(configBytes)
            requestCount += 1
            onDebug?.invoke(
                "req=$requestCount t=$playerTimeMs selected=${initializedItags.joinToString(",")} " +
                    "cookie=${cookie != null} token=${streams.poToken != null}",
            )
            val response = client.send(url, request)
            onDebug?.invoke(
                "resp http=${response.httpCode} parts=${response.partCount} " +
                    "headers=${response.mediaHeaders.size} media=${response.mediaBytes.size} " +
                    "status=${response.streamProtectionStatus?.status} " +
                    "error=${response.error?.type} redirect=${response.redirectUrl != null} " +
                    "reload=${response.reloadPlayerResponse}",
            )
            val redirect = response.redirectUrl?.takeIf { it.isNotBlank() }
            if (redirect != null) {
                // SABR sunucusu yönlendirmeyi medya ile aynı yanıtta gönderebilir: URL'i
                // sonraki istekler için güncelle ama bu yanıttaki medyayı atma. Yalnız
                // yönlendirmeden ibaret yanıt (medya/çerez/hata yok) aynı çağrıda izlenir.
                url = redirect
                val redirectOnly = response.mediaHeaders.isEmpty() &&
                    response.mediaBytes.isEmpty() &&
                    response.error == null &&
                    response.streamProtectionStatus == null &&
                    response.nextCookie == null
                if (redirectOnly && redirectsThisCall < MAX_REDIRECT_HOPS) {
                    redirectsThisCall += 1
                    onDebug?.invoke("redirect-only hop=$redirectsThisCall")
                    continue
                }
                if (redirectOnly) throw IOException("sabr: redirect limit")
            }
            handle(response)
            return
        }
    }

    private fun buildRequest(config: ByteArray): SabrAbrRequest {
        val selected = if (requestCount == 0) emptyList() else initializedItags.toList()
        return SabrAbrRequest(
            ustreamerConfig = config,
            clientVersion = streams.clientVersion.ifBlank { DEFAULT_CLIENT_VERSION },
            playerTimeMs = playerTimeMs.coerceAtLeast(0L),
            videoItags = listOf(streams.videoItag),
            audioItags = listOf(streams.audioItag),
            poToken = streams.poToken
                ?.takeIf { it.isNotBlank() }
                ?.let { decodeBase64(it) },
            playbackCookie = cookie,
            selectedFormatItags = selected,
            stickyResolution = streams.videoHeight.takeIf { it > 0 },
        )
    }

    private fun handle(response: SabrResponse) {
        val error = response.error
        if (error != null) {
            throw IOException(sanitizeError(error))
        }
        if (response.reloadPlayerResponse) {
            throw IOException("sabr: reload player response")
        }
        if (response.httpCode !in 200..299) {
            throw IOException("sabr: http ${response.httpCode}")
        }
        responsesHandled += 1

        var ownBytes = 0
        for (header in response.mediaHeaders) {
            headersByHeaderId[header.headerId] = header
            if (header.isInitializationSegment && header.itag > 0) {
                val first = initializedItags.add(header.itag)
                // Sunucu, seçili format kimlikleri eksikse takip yanıtlarında başlatma
                // segmentini yeniden gönderebiliyor; ikinci EBML başlığı akışı bozar.
                if (!first && header.itag == itag) continue
            }
            if (header.itag != itag) continue
            val endMs = (header.startMs + header.durationMs).coerceAtLeast(0L)
            if (endMs > playerTimeMs) playerTimeMs = endMs
            val bytes = response.mediaBytes[header.headerId]
            if (bytes != null && bytes.isNotEmpty()) {
                chunks.addLast(bytes)
                ownBytes += bytes.size
            }
        }

        val previousCookie = cookie
        val newCookie = response.nextCookie
        val cookieChanged = newCookie != null &&
            !(previousCookie != null && previousCookie.contentEquals(newCookie))
        if (newCookie != null) cookie = newCookie

        if (response.streamProtectionStatus?.status ==
            StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED
        ) {
            val attestation = IOException("sabr: attestation required")
            failure = attestation
            // Bu yanıtta gelen (nadir) medya önce tüketilsin; sonra hata yükselir.
            if (ownBytes == 0) throw attestation
            return
        }

        if (ownBytes > 0) {
            consecutiveEmpty = 0
            deliveredAny = true
            return
        }
        consecutiveEmpty += 1
        val progress = cookieChanged
        if (!progress) {
            if (responsesHandled == 1) {
                throw IOException("sabr: empty media response")
            }
            // Hiç medya gelmeden ilerleme durdu: bu akış sonu değil, sunucu bu formatı vermiyor.
            if (!deliveredAny) throw IOException(NO_MEDIA)
            eof = true
            return
        }
        if (consecutiveEmpty >= maxConsecutiveEmpty) {
            if (!deliveredAny) throw IOException(NO_MEDIA)
            eof = true
        }
    }

    private fun sanitizeError(error: SabrError): String {
        val type = error.type
            .filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
            .take(64)
            .ifBlank { "error" }
        return "sabr: $type (code ${error.code})"
    }

    private fun decodeBase64(raw: String): ByteArray? {
        val cleaned = raw.filterNot { it.isWhitespace() }
        if (cleaned.isEmpty()) return null
        val padding = (4 - cleaned.length % 4) % 4
        val padded = cleaned + "=".repeat(padding)
        return runCatching { Base64.getUrlDecoder().decode(padded) }
            .recoverCatching { Base64.getDecoder().decode(padded) }
            .getOrNull()
    }

    private companion object {
        /** Player yanıtında sürüm yoksa zorunlu `clientInfo.clientVersion` için son çare. */
        const val DEFAULT_CLIENT_VERSION = "2.20261215.00.00"
        /** Aynı okuma çağrısında izlenecek saf yönlendirme üst sınırı (sonsuz döngü yok). */
        const val MAX_REDIRECT_HOPS = 4

        /** Sunucu bu format için medya vermiyor (hiç medya sunulmadan ilerleme durdu). */
        const val NO_MEDIA = "sabr: no media"
    }
}
