package dev.eytb.download

import dev.eytb.gate.ContentSource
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
    fun plan(video: VideoId): DownloadSpec = DownloadSpec.from(deps.require().content.streams(video))

    private fun Deps?.require(): Deps =
        this ?: throw IllegalStateException(
            "DownloadRuntime kurulmadı — indirme başlatılamaz (fail-closed)",
        )

    /** Kök dizin; teşhis ve runbook için tek yerden. */
    fun rootOrNull(): File? = depsOrNull()?.library?.root
}
