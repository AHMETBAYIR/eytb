package dev.eytb.canary

import java.util.Properties
import kotlin.system.exitProcess

/**
 * Günlük canary giriş noktası.
 *
 * Çıkış kodu sözleşmesi CI için kritiktir: **herhangi bir başarısızlık sıfır olmayan
 * kodla çıkmalıdır**, yoksa kırılma sessizce geçer.
 */
fun main() {
    println("eytb canary")
    println("extractor: org.schabi.newpipe ${ExtractorVersion.value}")

    try {
        println("check: ${CanaryCheck.run()}")
        println("RESULT: PASS")
    } catch (e: Throwable) {
        System.err.println("RESULT: FAIL — ${e::class.simpleName}: ${e.message}")
        e.printStackTrace()
        exitProcess(1)
    }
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
