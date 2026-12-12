package dev.eytb.data

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response

/**
 * Extractor'ın ağ ihtiyacını [HttpFetcher] üzerinden karşılar.
 *
 * `internal`: bu adaptör uygulama kodunun görmesi gereken bir şey değil; tek geçerli
 * yol [NewPipeContentSource] fabrikası.
 */
internal class ExtractorDownloader(private val fetcher: HttpFetcher) : Downloader() {

    override fun execute(request: Request): Response {
        val result = fetcher.execute(
            method = request.httpMethod(),
            url = request.url(),
            headers = request.headers() ?: emptyMap(),
            body = request.dataToSend(),
        )

        return Response(
            result.code,
            "",
            result.headers,
            String(result.body, Charsets.UTF_8),
            result.url,
        )
    }
}
