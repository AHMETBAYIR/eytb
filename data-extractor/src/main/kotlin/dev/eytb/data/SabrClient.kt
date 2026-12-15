@file:Suppress("ArrayInDataClass")

package dev.eytb.data

/**
 * SABR/UMP istemcisi — saf HTTP taşıyıcı ([HttpFetcher]) üzerinde tek bir
 * `VideoPlaybackAbrRequest` gönderir ve UMP yanıtını yapılandırılmış [SabrResponse]'a çevirir.
 *
 * REPORT §3'te ölçülen minimal istek: yalnız `User-Agent` + `Content-Type:
 * application/octet-stream` yeterli; `Origin`, `Referer`, istemci sürüm başlıkları ve
 * çerezler eklenmeden aynı yanıt alındı. Adres imzalıdır ve **loglanmaz**; hata
 * sonuçları URL/imza/yanıt gövdesi taşımaz.
 */
class SabrClient(
    private val fetcher: HttpFetcher,
    private val userAgent: String,
    private val visitorData: String? = null,
) {

    fun send(url: String, request: SabrAbrRequest): SabrResponse {
        val body = SabrProto.encodeAbrRequest(request)
        val headers = buildMap {
            put("User-Agent", listOf(userAgent))
            put("Content-Type", listOf(CONTENT_TYPE_REQUEST))
            // GVS, oturumu imzalı PO token'ın bağlandığı ziyaretçiye bağlar.
            visitorData?.takeIf { it.isNotBlank() }?.let { put("X-Goog-Visitor-Id", listOf(it)) }
        }
        val result = try {
            fetcher.execute(
                method = "POST",
                url = url,
                headers = headers,
                body = body,
            )
        } catch (e: Exception) {
            return SabrResponse(
                httpCode = 0,
                error = SabrError(type = "sabr.transport_error", code = -1),
            )
        }

        if (result.code !in 200..299) {
            return SabrResponse(
                httpCode = result.code,
                error = SabrError(type = "sabr.http_error", code = result.code),
            )
        }

        val contentType = result.headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value
            ?.firstOrNull()
            .orEmpty()
        if (!contentType.trim().startsWith(CONTENT_TYPE_UMP, ignoreCase = true)) {
            return SabrResponse(
                httpCode = result.code,
                error = SabrError(type = "sabr.unexpected_content_type", code = result.code),
            )
        }

        val parts = SabrUmp.parse(result.body)
        var streamProtectionStatus: StreamProtectionStatus? = null
        var nextCookie: ByteArray? = null
        var redirectUrl: String? = null
        var error: SabrError? = null
        var reloadPlayerResponse = false
        var truncated = false
        val mediaHeaders = ArrayList<MediaHeader>()
        val formats = ArrayList<FormatInitializationMetadata>()
        val media = LinkedHashMap<Int, java.io.ByteArrayOutputStream>()

        for (part in parts) {
            if (part.partial) {
                truncated = true
                continue
            }
            when (part.type) {
                SabrUmp.MEDIA_HEADER -> runCatching { MediaHeader.decode(part.payload) }
                    .getOrNull()
                    ?.let { mediaHeaders += it }

                SabrUmp.MEDIA -> {
                    val split = SabrUmp.splitMedia(part.payload) ?: continue
                    val (headerId, bytes) = split
                    media.getOrPut(headerId) { java.io.ByteArrayOutputStream() }.write(bytes)
                }

                SabrUmp.NEXT_REQUEST_POLICY -> runCatching { NextRequestPolicy.decode(part.payload) }
                    .getOrNull()
                    ?.let { policy -> policy.playbackCookie?.let { nextCookie = it } }

                SabrUmp.FORMAT_INITIALIZATION_METADATA ->
                    runCatching { FormatInitializationMetadata.decode(part.payload) }
                        .getOrNull()
                        ?.let { formats += it }

                SabrUmp.SABR_REDIRECT -> runCatching { SabrRedirect.decode(part.payload) }
                    .getOrNull()
                    ?.url
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { redirectUrl = it }

                SabrUmp.SABR_ERROR -> runCatching { SabrError.decode(part.payload) }
                    .getOrNull()
                    ?.let { error = it }

                SabrUmp.STREAM_PROTECTION_STATUS ->
                    runCatching { StreamProtectionStatus.decode(part.payload) }
                        .getOrNull()
                        ?.let { streamProtectionStatus = it }

                SabrUmp.RELOAD_PLAYER_RESPONSE -> reloadPlayerResponse = true
            }
        }

        if (truncated && error == null) {
            error = SabrError(type = "sabr.truncated_response", code = -1)
        }

        return SabrResponse(
            httpCode = result.code,
            streamProtectionStatus = streamProtectionStatus,
            nextCookie = nextCookie,
            redirectUrl = redirectUrl,
            error = error,
            mediaHeaders = mediaHeaders,
            mediaBytes = media.mapValues { it.value.toByteArray() },
            formats = formats,
            reloadPlayerResponse = reloadPlayerResponse,
            partCount = parts.size,
        )
    }

    private companion object {
        const val CONTENT_TYPE_REQUEST = "application/octet-stream"
        const val CONTENT_TYPE_UMP = "application/vnd.yt-ump"
    }
}

data class SabrResponse(
    val httpCode: Int,
    val streamProtectionStatus: StreamProtectionStatus? = null,
    val nextCookie: ByteArray? = null,
    val redirectUrl: String? = null,
    val error: SabrError? = null,
    val mediaHeaders: List<MediaHeader> = emptyList(),
    val mediaBytes: Map<Int, ByteArray> = emptyMap(),
    val formats: List<FormatInitializationMetadata> = emptyList(),
    val reloadPlayerResponse: Boolean = false,
    val partCount: Int = 0,
) {
    val ok: Boolean get() = httpCode in 200..299 && error == null
}
