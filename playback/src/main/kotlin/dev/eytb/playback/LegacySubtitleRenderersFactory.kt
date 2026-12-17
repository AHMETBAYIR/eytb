package dev.eytb.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer

/**
 * Metin çözücüsünde **eski (legacy) yol**u açar — altyazının Media3 1.11'de hiç görünmemesinin tek sebebi.
 *
 * ## Ölçülen hata (cihit 34, cihazda 2026-12-13)
 *
 * ```
 * E ExoPlayerImplInternal: Caused by: java.lang.IllegalStateException:
 *   Legacy decoding is disabled, can't handle application/ttml+xml samples
 *   (expected application/x-media3-cues).
 * ```
 *
 * Altyazı **seçiliyor** (CC düğmesi kırmızı, `Tracks` metin izini seçili bildiriyor) ama hiç metin
 * çizilmiyor. Sebep Media3 1.8'deki mimari değişiklik: altyazı ayrıştırması **extractor**'a taşındı
 * ve `TextRenderer` artık yalnız önceden ayrıştırılmış `application/x-media3-cues` örneklerini
 * kabul ediyor (`TextRenderer.assertLegacyDecodingEnabledIfRequired`).
 *
 * ## Neden `ProgressiveMediaSource` + `SubtitleExtractor` değil
 *
 * O yol da çalışırdı (`DefaultMediaSourceFactory` altyazı çocuklarını böyle kuruyor), ama
 * `ProgressiveMediaSource`'ta **`setTreatLoadErrorsAsEndOfStream` yok**. O bayrak bizim için
 * pazarlık konusu değil: altyazı videonun **eki**dir, `timedtext` 403/429 dönerse video oynamaya
 * devam etmelidir. `SingleSampleMediaSource`'ta bayrak var (`SubtitleSources`), dolayısıyla
 * kaynak kurulumunu değiştirmek yerine çözücüde legacy yolu açıyoruz — Media3'ün bu geçiş için
 * bıraktığı resmî anahtar (`TextRenderer.experimentalSetLegacyDecodingEnabled`).
 *
 * ## Neden renderer fabrikası
 *
 * `TextRenderer`'ı `ExoPlayer.Builder` kendi kuruyor ve `DefaultRenderersFactory`'de açık bir
 * ayar yok; tek genişleme noktası `buildTextRenderers`. Bu yüzden fabrika alt sınıflanıyor:
 * Media3'ün kurduğu **aynı** renderer nesnesine bayrak basılıyor, ikinci bir renderer eklenmiyor
 * (ikincisi iki kez metin çizerdi).
 */
@UnstableApi
internal class LegacySubtitleRenderersFactory(
    context: Context,
    private val enable: Boolean = true,
) : DefaultRenderersFactory(context) {

    init {
        // **Kare düşürme eşiği** (ADR-0039, 2026-12-17): Media3 1.11 varsayılanı
        // `DEFAULT_LATE_THRESHOLD_TO_DROP_DECODER_INPUT_US` (15 ms) ile "geç kalacak"
        // tahmin edilen decoder girdisini düşürür. Cihazda temiz 720p HLS oynatmada
        // (Bilgili Naci 11, HLS video-95, AVC, zero-touch 1 Hz sayaç logu) varsayılanla
        // 30 sn'de +764 çizildi/+9 düşürüldü (%1,16) ölçüldü; `C.TIME_UNSET` ile bu
        // mekanizma kapatılınca +1115 çizildi/+0 düşürüldü (%0,0). Kare decoder'dan
        // geçer; gerçekten geç kalanı renderer kendi 30 ms eşiğiyle düşürmeye devam eder.
        experimentalSetLateThresholdToDropDecoderInputUs(C.TIME_UNSET)
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        if (!enable) return
        // Fabrikanın az önce eklediği metin çözücüsü: süper çağrıdan sonra listede duruyor.
        out.filterIsInstance<TextRenderer>().forEach { renderer ->
            renderer.experimentalSetLegacyDecodingEnabled(true)
        }
    }
}
