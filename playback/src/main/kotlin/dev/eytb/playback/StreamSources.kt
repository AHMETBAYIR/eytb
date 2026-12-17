package dev.eytb.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import dev.eytb.data.SabrClient
import dev.eytb.gate.SabrStreams
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.LogRef
import java.io.ByteArrayInputStream

/**
 * [VideoStreams]'ten oynatılabilir [MediaSource] üretir. Oynatıcı modülünün kalbi.
 *
 * ## Yol (docs/research/ticket-07-playback.md §1.3, §"eytb için öneri")
 *
 * YouTube muxed akış vermiyor ve **DASH manifest URL'i de vermiyor**
 * (`getDashMpdUrl()` = `""`, ölçüldü). Elimizde yalnızca bayt aralığıyla sunulan iki
 * tek-parça dosya var. Bu yüzden `:data-extractor`, extractor'ın kendi üreticisiyle
 * (`YoutubeProgressiveDashManifestCreator`) her parça için **tek `Representation`'lı**
 * bir MPD üretiyor ve [VideoStreams] içinde taşıyor. Burada o iki metin Media3'ün
 * kendi ayrıştırıcısıyla parse edilip iki `DashMediaSource`'a, sonra
 * `MergingMediaSource(true, true, video, audio)` ile tek zaman çizelgesine dönüşüyor.
 *
 * `clipDurations = true` ölçülmüş bir gereklilik: aynı videonun sesi 19.133 s, videosu
 * 18.933 s (ticket-07 §1.3) — kırpılmazsa `MergingMediaSource` uyumsuz sürelerle
 * çalışır. `adjustPeriodTimeOffsets = true` ise iki ayrı manifestin period kaymasını
 * hizalar. İki manifestin de tek period'u var, yani "eşit period sayısı" koşulu sağlanır.
 *
 * ## `sidx` ofsetleri hakkında doğrulanmış not (Media3 1.11.1 kaynağından okundu)
 *
 * Üretilen MPD'de `SegmentBase@indexRange` **dosya içi mutlak** bayt aralığıdır
 * (`indexStart-indexEnd`). Media3 bunu iki yerde kullanır:
 *
 * 1. `DashManifestParser.parseSegmentBase` → `SingleSegmentBase(indexStart, indexLength)`;
 *    `getIndex()` → `RangedUri(null, indexStart, indexLength)`, `DashUtil.buildDataSpec`
 *    bu aralığı `DataSpec.position` yapar. Yani `indexStart` yalnızca **indeks isteğinin**
 *    başlangıcıdır.
 * 2. `InitializationChunk` `DefaultExtractorInput`'u `loadDataSpec.position` ile kurar,
 *    dolayısıyla `ExtractorInput.getPosition()` dosya içi mutlaktır.
 *    `FragmentedMp4Extractor.onLeafAtomRead` → `parseSidx(data, input.getPosition())`
 *    (`FragmentedMp4Extractor.java` 1.11.1, satır ~772) ve orada
 *    `offset = inputPosition + first_offset`, sonra her referansta `offset += size`.
 *    Yani `sidx`'ten çıkan segment ofsetleri zaten **dosya mutlağı**;
 *    `DashWrappingSegmentIndex.getSegmentUrl` onları doğrudan `RangedUri` yapar.
 *
 * **Sonuç: `indexRange.start` ikinci kez eklenmiyor.** Bu, canary'nin
 * (`canary/…/DashManifestProbe.kt`) elle yaptığı hesabın aynısı — orada da
 * `indexStart + boxSize + firstOffset` kullanılıyor. Manifesti "düzeltmek" için
 * `indexRange`'e ofset eklemek oynatmayı bozar.
 *
 * ## Yedek yol
 *
 * DASH kurulumu (parse ya da kaynak oluşturma) herhangi bir nedenle patlarsa iki
 * `ProgressiveMediaSource` aynı şekilde merge edilir ve hangi yolun kullanıldığı
 * loglanır. YouTube progressive GET'leri kısıyor (ticket-07 §1.2/b), yani bu yol
 * *çalışabilir ama yavaş*; birincil yol değil, teşhis yedeği.
 *
 * ## Canlı yayın (ticket 37)
 *
 * Canlıda yol **tek**: extractor'ın verdiği HLS manifesti (`VideoStreams.liveHlsUrl`) →
 * `HlsMediaSource`. Neden DASH değil, ölçülmüş gerekçe `:data-extractor/StreamRouting`
 * KDoc'unda (canlı yayında `sq=0` artık sunulmuyor; DASH üreticileri manifest üretemiyor).
 * Media3 HLS'i **canlı** oynatıyor: kayan pencere, canlı uçtan devam, manifesti kendi
 * yeniliyor. Bu yüzden canlıda progressive yedeği **yoktur** (tek parça dosya yok, `url`
 * `sq=0`'sız taban adres) — DASH kurulamazsa hata anlamlı bir sonuca dönüşür, sessiz
 * "yavaş yol"a düşülmez.
 */
/**
 * DASH yolunda videoyla birleştirilecek **ses manifestleri** (saf, JVM testli):
 * dublaj varsa her izin kendi manifesti ([VideoStreams.audioTracks] sırasıyla, özgün ilk),
 * yoksa yalnız seçili sesin manifesti ([VideoStreams.audioDashManifest]).
 */
internal fun dashAudioManifestTexts(streams: VideoStreams): List<String> =
    streams.audioTracks.map { it.dashManifest }.ifEmpty { listOf(streams.audioDashManifest) }

@UnstableApi
internal class StreamSources(private val dataSourceFactory: DataSource.Factory) {

    class Built(val source: MediaSource, val path: SourcePath)

    /**
     * **HLS'in progressive yedeği** (ADR-0017) — yalnız HLS yolu seçiliyken ve
     * `streams.progressiveUrl` doluysa anlamlıdır (`web_embedded` yedeği HLS ile birlikte
     * itag 18'i de verir). Oynatma sırasında HLS kaynaklı hata alınırsa `PlaybackService`
     * tek seferlik bu kaynağa düşer; `null` = yedek yok (kart gösterilir).
     */
    fun progressiveFallback(streams: VideoStreams, mediaItem: MediaItem): Built? {
        val url = streams.progressiveUrl?.takeIf { it.isNotBlank() } ?: return null
        return Built(singleProgressive(url, streams, mediaItem), SourcePath.PROGRESSIVE_SINGLE)
    }

    /** Önce DASH, olmazsa progressive. Canlıda **yalnız HLS**. Asla `null`, asla yarım kaynak. */
    fun build(streams: VideoStreams, mediaItem: MediaItem): Built {
        // Canlı yayın: tek manifest (HLS), yedek yol yok (yukarıdaki KDoc).
        if (streams.isLive) return Built(hls(streams, mediaItem), SourcePath.HLS_LIVE)
        // SABR adaptif seçimi (web_embedded VP9/Opus): HLS/progressive'ten önce.
        streams.sabr?.let { sabr ->
            return Built(sabrVod(streams, sabr, mediaItem), SourcePath.SABR_VOD)
        }
        // Kayıt (VOD) HLS'i: `web_embedded` yedeğinden (YouTube oturum kapısı). Playlist ve
        // parça adreslerindeki `n` (nsig) değerleri okuma sırasında `hlsNsig` ile değiştirilir.
        if (streams.hlsUrl != null) {
            return Built(hlsVod(streams, mediaItem), SourcePath.HLS_VOD)
        }
        // Tek dosyalık (muxed) progressive akış: yedeğin HLS'siz hali.
        if (streams.progressiveUrl != null) {
            return Built(singleProgressive(streams.progressiveUrl, streams, mediaItem), SourcePath.PROGRESSIVE_SINGLE)
        }

        // Altyazı **her iki** yolda da aynı şekilde eklenir: video/ses birleşiminin üstüne
        // bir çocuk daha (`SubtitleSources`). Kurulamazsa altyazısız devam eder — bir metin
        // izi yüzünden video açılmamalı.
        val (base, path) = try {
            dash(streams, mediaItem) to SourcePath.DASH_MERGED
        } catch (e: Exception) {
            // Sessiz düşüş yok: hangi yolun kullanıldığı ve DASH'in neden kurulamadığı
            // hem logda hem sonuçta görünür (SourcePath).
            android.util.Log.w(
                TAG,
                "DASH kaynağı kurulamadı, progressive'e düşülüyor: " +
                    "${e.javaClass.simpleName}: ${LogRef.redact(e.message.orEmpty())}",
            )
            progressive(streams, mediaItem) to SourcePath.PROGRESSIVE_MERGED
        }

        return Built(SubtitleSources.merge(base, streams.subtitles, dataSourceFactory), path)
    }

    /**
     * **Canlı yayın** kaynağı: extractor'ın HLS manifesti (ticket 37).
     *
     * Manifest adresi `:data-extractor`'dan, kapıdan geçmiş [VideoStreams] içinde geliyor;
     * burada üretilen bir adres yok (ADR-0001). Altyazı canlıda da eklenir: HLS'in kendi
     * metin izleri yok, ayrı `timedtext` parçaları var.
     */
    /**
     * **Kayıt (VOD) HLS'i** — yedek yolun (web_embedded) seçilen varyant playlist'i.
     *
     * `HlsMediaSource`'a giden `DataSource.Factory` [NsigRewriteDataSource] ile sarılır:
     * playlist metinlerindeki ve parça adreslerindeki `n` değerleri `streams.hlsNsig`
     * eşlemesiyle değiştirilir (ham değerle googlevideo 403 döner). Varyant seçimi yedeği
     * üreten katmanda yapılır; burada tek playlist vardır (DASH yolundaki tek temsil gibi).
     */
    private fun hlsVod(streams: VideoStreams, mediaItem: MediaItem): MediaSource {
        val url = checkNotNull(streams.hlsUrl?.takeIf { it.isNotBlank() }) {
            "${LogRef.of(streams.videoId.value)}: HLS yedeği ama manifest adresi yok"
        }
        val rewriting =
            NsigRewriteDataSource.Factory(
                dataSourceFactory,
                streams.hlsNsig,
                streams.hlsMaxHeight,
                streams.hlsPrefetchedPlaylists,
            )
        val base = HlsMediaSource.Factory(rewriting)
            .createMediaSource(mediaItem.buildUpon().setUri(Uri.parse(url)).build())
        return SubtitleSources.merge(base, streams.subtitles, dataSourceFactory)
    }

    /**
     * **SABR (UMP) adaptif akışı** — `web_embedded` yedeğinin VP9/Opus çifti.
     *
     * Video ve ses ayrı `ProgressiveMediaSource`'lardır: her biri kendi itag'inin bayt
     * akışını aynı `SabrStreams` oturumundan (`SabrDataSource` → `SabrStreamReader`) ister.
     * `DefaultExtractorsFactory` WebM/Matroska ayrıştırıcısını (`MatroskaExtractor`) içerir;
     * birleştirme, başlatma segmenti (`1a45dfa3`) + kümeler (`1f43b675`) olarak gelen WebM
     * baytlarını sırayla okur. Altyazı ek olarak `SubtitleSources` ile eklenir.
     */
    private fun sabrVod(streams: VideoStreams, sabr: SabrStreams, mediaItem: MediaItem): MediaSource {
        val uri = Uri.parse(sabr.url)
        val client = SabrClient(
            SabrHttpFetcher(),
            sabr.userAgent.ifBlank { DEFAULT_SABR_USER_AGENT },
            sabr.visitorData,
        )
        // **Zaman tabanlı seek** (2026-12-17): extractor sahte seek konumuyla seekable ilan
        // edilir; ExoPlayer seek'i bayt atlamak yerine hedef zamanı SabrDataSource'a taşır.
        val durationUs =
            if (streams.durationSeconds > 0) streams.durationSeconds * 1_000_000L else C.TIME_UNSET
        val extractors = SabrSeekPosition.extractors(durationUs)
        // Akış sunucu tarafından tempolu: birleşik (merge) yükleyicilerin park etmemesi için
        // kontrol aralığı sonsuz (Flow `SabrMediaSourceFactory.progressiveSource` ile aynı ders).
        val video = ProgressiveMediaSource.Factory(
            SabrDataSource.Factory(client, sabr, sabr.videoItag, uri),
            extractors,
        ).setContinueLoadingCheckIntervalBytes(Int.MAX_VALUE)
            .createMediaSource(
                mediaItem.buildUpon()
                    .setUri(uri)
                    .setMimeType(sabr.videoMime)
                    .build(),
            )
        val audio = ProgressiveMediaSource.Factory(
            SabrDataSource.Factory(client, sabr, sabr.audioItag, uri),
            extractors,
        ).setContinueLoadingCheckIntervalBytes(Int.MAX_VALUE)
            .createMediaSource(
                mediaItem.buildUpon()
                    .setUri(uri)
                    .setMimeType(sabr.audioMime)
                    .build(),
            )
        val base = MergingMediaSource(
            /* adjustPeriodTimeOffsets= */ true,
            /* clipDurations= */ true,
            video,
            audio,
        )
        return SubtitleSources.merge(base, streams.subtitles, dataSourceFactory)
    }

    /**
     * **Tek dosyalık (muxed) progressive akış** — yedek yolun (web_embedded) formatı.
     * Dosya sesi ve görüntüyü birlikte taşır; `ProgressiveMediaSource` ikisini de sunar,
     * ek bir birleştirme (merge) yoktur. Altyazı (varsa) normal yolla eklenir.
     */
    private fun singleProgressive(url: String?, streams: VideoStreams, mediaItem: MediaItem): MediaSource {
        val streamUrl = checkNotNull(url?.takeIf { it.isNotBlank() }) {
            "${LogRef.of(streams.videoId.value)}: yedek progressive akış adresi yok"
        }
        val base = ProgressiveMediaSource.Factory(dataSourceFactory)
            .createMediaSource(
                mediaItem.buildUpon()
                    .setUri(Uri.parse(streamUrl))
                    .setMimeType(streams.video.mimeType)
                    .build(),
            )
        return SubtitleSources.merge(base, streams.subtitles, dataSourceFactory)
    }

    private fun hls(streams: VideoStreams, mediaItem: MediaItem): MediaSource {
        val url = checkNotNull(streams.liveHlsUrl?.takeIf { it.isNotBlank() }) {
            "${LogRef.of(streams.videoId.value)}: canlı yayın ama HLS manifesti yok"
        }
        // Canlı HLS de yedekten geldiyse (`hlsNsig` dolu) playlist/parça adreslerindeki `n`
        // değerleri okuma sırasında yazılır (ADR-0021 canlı yedeği).
        val factory = if (streams.hlsNsig.isNotEmpty() || streams.hlsPrefetchedPlaylists.isNotEmpty()) {
            NsigRewriteDataSource.Factory(
                dataSourceFactory,
                streams.hlsNsig,
                prefetchedPlaylists = streams.hlsPrefetchedPlaylists,
            )
        } else {
            dataSourceFactory
        }
        val base = HlsMediaSource.Factory(factory)
            .createMediaSource(mediaItem.buildUpon().setUri(Uri.parse(url)).build())
        return SubtitleSources.merge(base, streams.subtitles, dataSourceFactory)
    }

    private fun dash(streams: VideoStreams, mediaItem: MediaItem): MediaSource {
        val parser = DashManifestParser()

        // BaseURI olarak `Uri.EMPTY` geçiliyor: üretilen MPD'nin `<BaseURL>`'ü mutlaktır
        // ve extractor onu tırnaksız yazıyor (canary bunu doğruluyor:
        // "BaseURL akış adresiyle aynı değil" assertion'ı). Yani göreli çözümleme yok.
        val videoManifest = ByteArrayInputStream(streams.videoDashManifest.toByteArray(Charsets.UTF_8))
            .use { parser.parse(Uri.EMPTY, it) }

        val factory = DashMediaSource.Factory(dataSourceFactory)

        // Sıra önemli: `MergingMediaSource` birincil kaynağın metadata'sını görünür yüzey
        // olarak kullanır; video birincil olsun.
        val video = factory.createMediaSource(videoManifest, mediaItem)
        // **Ses izleri** (dublaj, 2026-12-16): dublajlı videoda her dil ayrı manifestten gelir
        // (`VideoStreams.audioTracks`, özgün ilk). ExoPlayer seçili olmayan ses izlerini
        // yüklemez; seçim `Tracks` üzerinden yapılır (varsayılan özgün: `Role main`).
        val audioSources =
            dashAudioManifestTexts(streams).map { text ->
                val audioManifest = ByteArrayInputStream(text.toByteArray(Charsets.UTF_8))
                    .use { parser.parse(Uri.EMPTY, it) }
                factory.createMediaSource(audioManifest, mediaItem)
            }

        return MergingMediaSource(
            /* adjustPeriodTimeOffsets= */ true,
            /* clipDurations= */ true,
            video,
            *audioSources.toTypedArray(),
        )
    }

    /**
     * Yedek: aynı iki dosya, DASH manifesti olmadan.
     *
     * Dikkat: bu yolda `MediaItem`'ın `localConfiguration`'ında **imzalı akış adresi**
     * taşınır. Adres yalnızca süreç içinde, oynatıcının kendi nesnesinde durur;
     * kalıcılaştırılmaz ve oturum üzerinden denetleyiciye *verilmez* — `prepare()`
     * komutunun taşıdığı `MediaItem` yalnızca `mediaId` taşır.
     */
    private fun progressive(streams: VideoStreams, mediaItem: MediaItem): MediaSource {
        val factory = ProgressiveMediaSource.Factory(dataSourceFactory)

        val video = factory.createMediaSource(
            mediaItem.buildUpon()
                .setUri(streams.videoUrl)
                .setMimeType(streams.video.mimeType)
                .build(),
        )
        val audio = factory.createMediaSource(
            mediaItem.buildUpon()
                .setUri(streams.audioUrl)
                .setMimeType(streams.audio.mimeType)
                .build(),
        )

        return MergingMediaSource(
            /* adjustPeriodTimeOffsets= */ true,
            /* clipDurations= */ true,
            video,
            audio,
        )
    }

    private companion object {
        const val TAG = "EytbStreamSources"

        /** SABR akışı User-Agent taşımıyorsa gömme istemcinin Safari UA'sı. */
        const val DEFAULT_SABR_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/15.5 Safari/605.1.15,gzip(gfe)"
    }
}
