package dev.eytb.canary

import java.util.Properties

/**
 * Günlük canary giriş noktası.
 *
 * Çıkış kodu sözleşmesi CI için kritiktir: **herhangi bir başarısızlık sıfır olmayan
 * kodla çıkmalıdır**, yoksa kırılma sessizce geçer. Bu yüzden istisnalar burada
 * yutulmaz (eski iskelet sürümü yutuyordu ve her durumda 0 dönüyordu).
 *
 * Argüman verilirse o video kimliği kontrol edilir; verilmezse birincil konu kullanılır.
 */
fun main(args: Array<String>) {
    println("eytb canary")
    println("extractor: org.schabi.newpipe ${ExtractorVersion.value}")

    val videoId = args.firstOrNull() ?: CanaryCheck.SUBJECT_VIDEO_ID
    runCanaryAndExit(videoId)
}

/** Sürüm katalogundan derleme anında gömülen extractor sürümü. */
internal object ExtractorVersion {
    val value: String by lazy {
        val props = Properties()
        val stream = ExtractorVersion::class.java.getResourceAsStream("/eytb/canary.properties")
            ?: return@lazy "unknown (resource /eytb/canary.properties missing)"
        stream.use(props::load)
        props.getProperty("extractorVersion", "unknown")
    }
}
