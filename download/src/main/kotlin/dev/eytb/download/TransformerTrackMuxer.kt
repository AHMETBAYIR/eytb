package dev.eytb.download

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultMuxer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Ayrı ses + video dosyasını tek oynatılabilir MP4'e **kopyalar** (mux/remux).
 *
 * ## `setTransmuxAudio/Video(true)` neden zorunlu
 *
 * Media3 1.11.1 kaynağı (`TransformerUtil.shouldTranscodeAudio/Video`) şöyle başlıyor:
 * *"if composition.sequences.size() > 1 … return !composition.transmuxAudio"*. Yani iki
 * sequence'li (ses + görüntü) bir composition'da varsayılan `false` — **her iki parça da
 * yeniden kodlanır**. 20 dakikalık 720p videoda bu, 36.000 kareyi decode + encode etmek
 * demek: ölçülen tahmin 4–10 dakika CPU ve ciddi batarya, transmux ise I/O sınırlı 5–25 s
 * (araştırma §1.1). Bu yüzden iki bayrak da **her zaman** `true`; kodda opsiyonel değil.
 *
 * Transmux yolunda codec **açılmaz**: `EncodedSampleExporter` encoded buffer'ları doğrudan
 * muxer'a yazar. Bunun kanıtı `ExportResult.videoConversionProcess` /
 * `audioConversionProcess` alanlarıdır; [facts] onları insan okur metne çevirir ve kayda
 * yazılır (`video=2 audio=2`, `2 = CONVERSION_PROCESS_TRANSMUXED`).
 *
 * ## Thread modeli
 *
 * `Transformer` tek bir `Looper`'a bağlı; `start()` o thread'den çağrılmalı ve listener da
 * oraya post edilir. Her mux için kısa ömürlü bir `HandlerThread` kuruluyor: indirme
 * işçisi bloke olurken looper meşgul edilmiyor, ve mux bitince thread ölüyor. Servis ömrü
 * boyunca kalıcı bir mux thread'i, tek video indiren bir uygulamada gereksiz.
 *
 * ## Watchdog
 *
 * `Transformer`'ın 10 saniyelik muxer watchdog'u **kapatılmıyor** (araştırma §3.3):
 * `ERROR_CODE_MUXING_TIMEOUT` bir hata olarak döner, çağıran çift yoluna düşer. Kapatmak,
 * takılan bir mux'ta sonsuza kadar beklemek demek.
 */
@UnstableApi
class TransformerTrackMuxer(private val context: Context) : TrackMuxer {

    override fun mux(request: MuxRequest): MuxOutcome {
        val thread = HandlerThread("eytb-mux").apply { start() }
        val handler = Handler(thread.looper)
        val latch = CountDownLatch(1)
        val startedAt = System.currentTimeMillis()
        val result = AtomicReference<MuxOutcome?>(null)
        val transformerRef = AtomicReference<Transformer?>(null)

        try {
            handler.post {
                try {
                    val video = EditedMediaItem.Builder(MediaItem.fromUri(request.video.toURI().toString()))
                        // Süre önden verilir: `sidx` varken de muxer'ın `mvhd`'sini garanti eder
                        // ve oynatıcı için tek doğruluk kaynağı extractor'un süresidir.
                        .setDurationUs(request.durationUs)
                        .build()
                    val audio = EditedMediaItem.Builder(MediaItem.fromUri(request.audio.toURI().toString()))
                        .setDurationUs(request.durationUs)
                        .build()

                    val composition = Composition.Builder(
                        EditedMediaItemSequence.withVideoFrom(listOf(video)),
                        EditedMediaItemSequence.withAudioFrom(listOf(audio)),
                    )
                        // İKİSİ DE ZORUNLU. Kaldırılırsa yeniden kodlama başlar (bkz. sınıf notu).
                        .setTransmuxAudio(true)
                        .setTransmuxVideo(true)
                        .build()

                    val transformer = Transformer.Builder(context)
                        .setLooper(thread.looper)
                        .setMuxerFactory(DefaultMuxer.Factory().setVideoDurationUs(request.durationUs))
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                val elapsed = System.currentTimeMillis() - startedAt
                                val facts = facts(exportResult)
                                Log.i(
                                    TAG,
                                    "mux TAMAM ${elapsed}ms, ${exportResult.fileSizeBytes} B, $facts",
                                )
                                result.set(MuxOutcome.Muxed(elapsedMs = elapsed, facts = facts))
                                latch.countDown()
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                val elapsed = System.currentTimeMillis() - startedAt
                                Log.w(
                                    TAG,
                                    "mux HATA ${elapsed}ms ${exportException.errorCodeName}: " +
                                        "${exportException.message} — ${facts(exportResult)}",
                                    exportException,
                                )
                                result.set(
                                    MuxOutcome.Failed(
                                        "${exportException.errorCodeName}: ${exportException.message}",
                                    ),
                                )
                                latch.countDown()
                            }
                        })
                        .build()

                    transformerRef.set(transformer)
                    transformer.start(composition, request.output.absolutePath)
                    scheduleProgress(handler, transformer, request.onProgress)
                } catch (e: Exception) {
                    Log.e(TAG, "mux kurulamadı", e)
                    result.set(MuxOutcome.Failed("${e.javaClass.simpleName}: ${e.message}"))
                    latch.countDown()
                }
            }

            val finished = latch.await(MUX_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            if (!finished) {
                // Son çare: takılan export'u iptal et. Çıktı `.part` olarak kalır, çağıran siler.
                handler.post { runCatching { transformerRef.get()?.cancel() } }
                return MuxOutcome.Failed("mux zaman aşımı (${MUX_TIMEOUT_MINUTES} dk)")
            }
            return result.get() ?: MuxOutcome.Failed("mux sonuç üretmedi")
        } finally {
            thread.quitSafely()
        }
    }

    private fun scheduleProgress(
        handler: Handler,
        transformer: Transformer,
        onProgress: (Float?) -> Unit,
    ) {
        if (Looper.myLooper() != handler.looper) return
        val holder = ProgressHolder()
        val tick = object : Runnable {
            override fun run() {
                val state = runCatching { transformer.getProgress(holder) }.getOrDefault(-1)
                onProgress(if (state == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress / 100f else null)
                handler.postDelayed(this, PROGRESS_INTERVAL_MS)
            }
        }
        handler.postDelayed(tick, PROGRESS_INTERVAL_MS)
    }

    /**
     * `ExportResult`'tan tek satırlık kanıt. `2 = TRANSMUXED`, `1 = TRANSCODED`:
     * cihaz doğrulamasında "yeniden kodlanmadı" iddiasının makine okunur hâli.
     */
    private fun facts(result: ExportResult): String {
        val video = conversionName(result.videoConversionProcess)
        val audio = conversionName(result.audioConversionProcess)
        return "video=$video audio=$audio boyut=${result.fileSizeBytes}B"
    }

    private fun conversionName(value: Int): String = when (value) {
        ExportResult.CONVERSION_PROCESS_TRANSMUXED -> "transmux(${value})"
        ExportResult.CONVERSION_PROCESS_TRANSCODED -> "transcode(${value})"
        ExportResult.CONVERSION_PROCESS_TRANSMUXED_AND_TRANSCODED -> "transmux+transcode(${value})"
        ExportResult.CONVERSION_PROCESS_NA -> "na(${value})"
        else -> "bilinmeyen(${value})"
    }

    private companion object {
        const val TAG = "EytbMux"

        /**
         * 6 saat değil: mux I/O sınırlı ve 300 MB için onlarca saniye. Üst sınır, servis
         * `dataSync` bütçesinin (24 saatte 6 saat) altında kalmalı ki sistem bizi
         * öldürmeden önce biz durabilelim. `onTimeout` yine de ayrıca ele alınıyor.
         */
        const val MUX_TIMEOUT_MINUTES = 30L

        const val PROGRESS_INTERVAL_MS = 500L
    }
}
