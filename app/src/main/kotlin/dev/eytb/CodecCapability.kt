package dev.eytb

import android.media.MediaCodecList

/**
 * Cihazın **çözebildiği** video kodek aileleri.
 *
 * ## Neden burada, `:data-extractor`'da değil
 *
 * Kodek tercihi ürün kararı: **AV1 → VP9 → H.264**, çünkü aynı görüntü kalitesini daha az
 * veriyle veriyorlar. Ama tercih sırası tek başına yetmez — cihazın o kodeki çözemediği
 * durumda seçmek videoyu **açılmaz** yapar. Yeteneği yalnız Android bilir, o yüzden ölçüm
 * `:app`'te duruyor; `:data-extractor` Android'siz kalıyor (testleri ve canary JVM'de koşuyor).
 *
 * `:app` bu kümeyi `NewPipeContentSource`'a geçirir; seçici yalnız bu kümenin içinden seçer.
 * Boş küme dönerse çağıran taraf **H.264'e** düşer (evrensel taban) — bu yüzden `avc1`
 * her durumda kümeye eklenir.
 *
 * ## Neden `MediaCodecList`, `MediaPlayer` denemesi değil
 *
 * Kodeki fiilen denemek (küçük bir akış açıp hatayı yakalamak) doğru cevabı verirdi ama
 * oynatma yolunda **ağ isteği** ve gecikme demek. `MediaCodecList` cihazın kendi bildirimidir;
 * yanlış pozitif ihtimali düşük, maliyeti sıfır.
 */
internal object CodecCapability {

    private const val AV1 = "av01"
    private const val VP9 = "vp9"
    private const val H264 = "avc1"

    /**
     * Cihazın donanım veya yazılım çözücüsüyle açabildiği aileler.
     *
     * `avc1` **her zaman** eklenir: seçici zaten ona düşebilmeli. Aksi hâlde cihaz hiçbir
     * kodek bildirmezse liste boş kalır ve video seçilemez.
     */
    fun supportedVideoCodecs(): Set<String> {
        val families = linkedSetOf(H264)
        runCatching {
            val codecs = MediaCodecList(MediaCodecList.ALL_CODECS)
            for (info in codecs.codecInfos) {
                if (info.isEncoder) continue
                val name = info.supportedTypes.joinToString(" ").lowercase()
                if (name.contains(AV1)) families += AV1
                if (name.contains(VP9)) families += VP9
            }
        }
        return families
    }
}
