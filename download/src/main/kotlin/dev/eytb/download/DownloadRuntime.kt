package dev.eytb.download

import dev.eytb.gate.ContentSource
import dev.eytb.gate.DownloadOption
import dev.eytb.policy.VideoId
import java.io.File

/**
 * Süreç ömürlü indirme bağı — [PlaybackRuntime]'ın indirme karşılığı.
 *
 * `DownloadService` sistem tarafından kurulur, ona kurucu argüman geçilemez; bu yüzden
 * bağımlılıklar (kapılı içerik kaynağı, kütüphane, oynatma kapısı, HTTP taşıyıcısı)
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
    fun plan(video: VideoId, optionId: String? = null): DownloadSpec =
        planWith(deps.require(), video, optionId)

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
        /** Popup'ta seçilen satırın **kimliği** (`video-137`, `audio-140`); `null` = seçim yok. */
        optionId: String? = null,
    ): DownloadSpec {
        // Seçilen kimlik **kapıdan yeniden** geçiyor (ticket 33): liste bir izin belgesi
        // değil, bir teklif (`:gate/DownloadOption`). `streams()` allowlist/pencere/bütçe
        // kararını bu çağrıda yine veriyor; kanal bu arada allowlist'ten çıktıysa
        // `ContentDenied` fırlar ve tek bayt inmedi.
        val streams = deps.content.streams(video, optionId)

        // Satır yeniden çözülen listede yoksa bile seçimin **şekli** korunuyor: kimlik ad
        // alanı (`audio-`/`video-`) türü söylüyor, tür de kaç iz ineceğini.
        val option = streams.downloadOptions.firstOrNull { it.id == optionId }
            ?: optionId?.let(DownloadOption::kindOnly)

        return DownloadSpec.from(streams, option)
    }

    private fun Deps?.require(): Deps =
        this ?: throw IllegalStateException(
            "DownloadRuntime kurulmadı — indirme başlatılamaz (fail-closed)",
        )

    /** Kök dizin; teşhis ve runbook için tek yerden. */
    fun rootOrNull(): File? = depsOrNull()?.library?.root
}
