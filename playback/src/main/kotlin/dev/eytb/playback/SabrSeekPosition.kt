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

    /**
     * Extractor'a verilecek gerçek seek konumu: sahte (zaman-kodlu) konumlarda **0** verilir.
     * Böylece `Mp4Extractor` atom-başlığı okuma durumuna döner ve sunucunun hedef zaman
     * yanıtıyla gelen **yeni başlatma segmentini** (ftyp/moov) baştan ayrıştırır; sahte dev
     * konumu verilseydi Mp4Extractor `position != 0` dalında parser durumunu sıfırlamaz ve
     * akış bozulur ("Kaynağa ulaşılamadı"). Matroska zaten konumu yok sayar.
     */
    fun seekPositionFor(position: Long): Long = if (position >= SEEK_FLAG) 0L else position

    fun extractors(durationUs: Long): ExtractorsFactory {
        val containers =
            DefaultExtractorsFactory()
                .setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
        return object : ExtractorsFactory {
            override fun createExtractors(): Array<Extractor> {
                val base = containers.createExtractors()
                return Array(base.size) { index ->
                    Seekable(base[index], durationUs) { containers.createExtractors()[index] }
                }
            }

            override fun createExtractors(
                uri: Uri,
                responseHeaders: Map<String, List<String>>,
            ): Array<Extractor> {
                val base = containers.createExtractors(uri, responseHeaders)
                return Array(base.size) { index ->
                    Seekable(base[index], durationUs) {
                        containers.createExtractors(uri, responseHeaders)[index]
                    }
                }
            }
        }
    }

    private fun wrapOutput(output: ExtractorOutput, durationUs: Long): ExtractorOutput =
        object : ExtractorOutput by output {
            override fun seekMap(seekMap: SeekMap) {
                output.seekMap(
                    SessionSeekMap(
                        seekMap.durationUs.takeIf { it != C.TIME_UNSET } ?: durationUs,
                    ),
                )
            }
        }

    private class Seekable(
        private var container: Extractor,
        private val durationUs: Long,
        private val recreate: () -> Extractor,
    ) : Extractor {
        private var output: ExtractorOutput? = null

        override fun sniff(input: ExtractorInput): Boolean = container.sniff(input)

        override fun init(output: ExtractorOutput) {
            this.output = output
            container.init(wrapOutput(output, durationUs))
        }

        override fun read(
            input: ExtractorInput,
            seekPosition: PositionHolder,
        ): Int = container.read(input, seekPosition)

        override fun seek(
            position: Long,
            timeUs: Long,
        ) {
            // **Sahte (zaman-kodlu) konumda extractor'ı tazele** (2026-12-17): SABR yanıtı
            // hedef zaman için başlatma segmentiyle (ftyp/moov veya EBML başlığı) yeniden
            // gelir. Mp4Extractor `position != 0` dalında atom-okuma durumunu sıfırlamadığı
            // için eski örnekle akış "konteyner çözülemedi" veriyordu; yeni bir extractor
            // örneği baştan init edilip 0'dan okutulur. Normal bayt konumlarında doğrudan
            // container.seek kullanılır.
            if (position >= SEEK_FLAG) {
                val saved = output
                if (saved != null) {
                    runCatching { container.release() }
                    val fresh = recreate()
                    container = fresh
                    fresh.init(wrapOutput(saved, durationUs))
                    fresh.seek(0L, timeUs)
                    return
                }
            }
            container.seek(position, timeUs)
        }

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
