/*
 * eytb — GPL-3.0. Kaynak: Flow (GPL-3.0), app/src/main/java/io/github/aedev/flow/player/sabr/
 * integration/SabrSeekPosition.kt — SABR akışı için sahte zaman-tabanlı seek konumu ve
 * seekable Matroska extractor sarmalayıcısı uyarlaması. Ayrıntı: docs/ATTRIBUTION.md.
 */
package dev.eytb.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.mkv.MatroskaExtractor

/**
 * **SABR akışında zaman tabanlı seek** (2026-12-17): SABR UMP akışı tek parça, indekssiz bir
 * WebM akışıdır; container onu "seek edilemez" bildirir ve ExoPlayer her seek'i başa sarar.
 * Bizim eski `SabrDataSource` bunu bayt atlayarak taklit ediyordu (`open(position)` → bayt
 * skip) — 3 dakikalık videoda başka kaliteye geçmek 38 MB indirmek demekti (30+ sn).
 *
 * Flow'un çözümü uyarlanıyor: extractor'lar `Seekable` sarmalayıcısıyla **seekable** ilan
 * edilir; seek noktasının bayt konumu gerçek akışta ulaşılamayan bir aralığa hedef zamanı
 * kodlar (`SEEK_FLAG | timeMs << 32`). ExoPlayer o konumu `SabrDataSource.open`'a verir;
 * kaynak hedef zamanı çözüp `SabrStreamReader`'ı `playerTimeMs = hedef` ile açar (UMP
 * sunucusu medyayı o andan verir). Böylece kalite değişimi ve uzak konuma sıçrama saniyeler
 * yerine tek istek gecikmesiyle yapılır.
 */
@UnstableApi
internal object SabrSeekPosition {
    private const val SEEK_FLAG = 1L shl 62
    private const val STRIDE = 1L shl 32

    fun of(timeMs: Long): Long = SEEK_FLAG + timeMs.coerceAtLeast(0) * STRIDE

    /** Tam seek noktası (kalan 0) ise hedef ms; başka türlü `null`. */
    fun targetMs(position: Long): Long? {
        if (position < SEEK_FLAG) return null
        val offset = position - SEEK_FLAG
        return if (offset % STRIDE == 0L) offset / STRIDE else null
    }

    /**
     * Sahte konumun kodladığı **zaman** (ms). Artık kalan kısım (bayt devamı) olsa bile zaman
     * `offset / STRIDE` ile elde edilir; SABR akışında bayt devamı global değildir, hedefe
     * yeniden zaman isteğiyle gidilir. Sahte olmayan konumda `null`.
     */
    fun timeMs(position: Long): Long? =
        if (position < SEEK_FLAG) null else (position - SEEK_FLAG) / STRIDE

    fun extractors(durationUs: Long): ExtractorsFactory {
        val containers =
            DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
        return object : ExtractorsFactory {
            override fun createExtractors(): Array<Extractor> =
                containers.createExtractors().map { Seekable(it, durationUs) }.toTypedArray()

            override fun createExtractors(
                uri: Uri,
                responseHeaders: Map<String, List<String>>,
            ): Array<Extractor> =
                containers.createExtractors(uri, responseHeaders)
                    .map { Seekable(it, durationUs) }
                    .toTypedArray()
        }
    }

    private class Seekable(
        private val container: Extractor,
        private val durationUs: Long,
    ) : Extractor {
        override fun sniff(input: ExtractorInput): Boolean = container.sniff(input)

        override fun init(output: ExtractorOutput) {
            container.init(
                object : ExtractorOutput by output {
                    override fun seekMap(seekMap: SeekMap) {
                        output.seekMap(
                            SessionSeekMap(
                                seekMap.durationUs.takeIf { it != C.TIME_UNSET } ?: durationUs,
                            ),
                        )
                    }
                },
            )
        }

        override fun read(
            input: ExtractorInput,
            seekPosition: PositionHolder,
        ): Int = container.read(input, seekPosition)

        override fun seek(
            position: Long,
            timeUs: Long,
        ) = container.seek(position, timeUs)

        override fun release() = container.release()

        override fun getUnderlyingImplementation(): Extractor = container.underlyingImplementation
    }

    private class SessionSeekMap(
        private val durationUs: Long,
    ) : SeekMap {
        override fun isSeekable(): Boolean = true

        override fun getDurationUs(): Long = durationUs

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints =
            SeekMap.SeekPoints(SeekPoint(timeUs, of(timeUs / 1000)))
    }
}
