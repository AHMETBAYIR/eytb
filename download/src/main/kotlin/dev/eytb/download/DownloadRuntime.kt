package dev.eytb.download

import dev.eytb.gate.ContentSource
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.VideoId
import java.io.File

/**
 * Süreç ömürlü indirme bağı — [PlaybackRuntime]'ın indirme karşılığı.
 *
 * `DownloadService` sistem tarafından kurulur, ona kurucu argüman geçilemez; bu yüzden
 * bağımlılıklar (kapılı içerik kaynağı, kütüphane, oynatma kapısı, HTTP taşıyıcısı, muxer)
 * buradan okunur. Kurulmamışsa servis **hiçbir şey indirmez** (fail-closed): bu, "yanlış
 * kurulum sessizce bir dosya üretsin" riskini kapatır.
 *
 * Kritik olan: [content] **kapılı** kaynak olmalı (`GatedContentSource`). Ham kaynağı
 * vermek, indirmenin allowlist kontrolünü atlaması demek olurdu (ADR-0001: yeni bir içerik
 * yolu aynı kapıdan geçmek zorunda).
 */
object DownloadRuntime {

    class Deps(
        /** `GatedContentSource` — indirme de oynatma gibi aynı kapıdan geçer. */
        val content: ContentSource,
        val library: LocalLibrary,
        val gate: LocalPlaybackGate,
        val http: RangeHttp,
        val muxer: TrackMuxer,
        val freeBytes: () -> Long,
        val maxBytes: Long = DownloadPipeline.DEFAULT_MAX_BYTES,
        /**
         * **Canlı** ilerleme tahtası (ticket 27): arayüzün `%42` ve "kalan MB"yı
         * okuyabildiği tek yer. Defter (.kitap.tsv) durumu tutar, ilerlemeyi tutmaz —
         * her %1 için dosyanın tamamını yeniden yazmak yarım yazma riski demekti.
         */
        val progress: DownloadProgressBoard = DownloadProgressBoard(),
    )

    @Volatile
    private var deps: Deps? = null

    fun install(value: Deps) {
        deps = value
    }

    fun depsOrNull(): Deps? = deps

    /**
     * Bir videoyu çözer ve indirme planına çevirir. **Kısa yol yok**: `streams()` çağrısı
     * `GatedContentSource.streams` üzerinden gider, yani allowlist dışı bir video için
     * `ContentDenied` fırlar ve indirme hiç başlamaz (ticket 09'un son kriteri).
     */
    fun plan(video: VideoId): DownloadSpec = planWith(deps.require(), video)

    /**
     * [plan]'ın bağımlılığı **açıkça** alan hâli.
     *
     * Neden gerekli: `DownloadService` artık işi kuyruğa alırken `Deps`i yakalıyor. Aksi
     * hâlde indirme sürerken profil değiştirilirse `plan()` **yeni** profilin kapısından
     * (ve yeni profilin allowlist'inden) çözerdi — yani bir çocuğun indirmesi diğerinin
     * izniyle başlar, kaydı da diğerinin defterine yazılırdı. Yakalanan `Deps` kuyruktaki
     * işin **kimliğini** sabitliyor.
     */
    fun planWith(
        deps: Deps,
        video: VideoId,
    ): DownloadSpec = DownloadSpec.from(muxable(deps, video, deps.content.streams(video)))

    /**
     * İndirme hattı mux için **MP4 (avc1)** ister: `Transformer`'ın MP4 muxer'ı webm
     * çiftiyle çalışmaz (`DownloadSpec.MP4_VIDEO`). Oynatma ise cihazın çözebildiği
     * kodeki seçiyor — çoğu zaman VP9, yani **webm**.
     *
     * Bu fark ticket 43'te gerçek bir DVR indirmesini durdurdu: DVR kaydında seçilen temsil
     * `video/webm` geldi ve `DownloadSpec` doğru şekilde reddetti. Çözüm seçimi değiştirmek
     * değil, **indirme için** MP4 bir temsil istemektir: aynı extraction'ın `videoOptions`
     * listesinde avc1 ailesi varsa en yükseği istenir (ikinci extraction yalnız bu durumda;
     * zaten MP4 olan akışta tek extraction).
     *
     * avc1 seçeneği yoksa akış olduğu gibi bırakılır ve `DownloadSpec` yine fail-closed
     * reddeder: webm'i MP4'e mux'lamaya çalışıp bozuk dosya üretmek daha kötü olurdu.
     */
    private fun muxable(deps: Deps, video: VideoId, streams: VideoStreams): VideoStreams {
        if (streams.video.mimeType.equals(DownloadSpec.MP4_VIDEO, ignoreCase = true)) return streams
        if (streams.isLive) return streams

        val mp4 = streams.videoOptions.firstOrNull { it.codec.equals(AVC1, ignoreCase = true) }
            ?: return streams
        return runCatching { deps.content.streams(video, mp4.id) }.getOrDefault(streams)
    }

    private const val AVC1 = "avc1"

    private fun Deps?.require(): Deps =
        this ?: throw IllegalStateException(
            "DownloadRuntime kurulmadı — indirme başlatılamaz (fail-closed)",
        )

    /** Kök dizin; teşhis ve runbook için tek yerden. */
    fun rootOrNull(): File? = depsOrNull()?.library?.root
}
