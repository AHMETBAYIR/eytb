package dev.eytb.canary

import dev.eytb.data.JsEvaluator

/**
 * Canary (JVM) için [JsEvaluator]: yt-dlp-ejs çözücü scriptini `node` sürecinde çalıştırır.
 *
 * Üründe motor WebView/V8'dir (`:app/WebViewJsEvaluator`). JVM'de WebView yoktur; iki QuickJS
 * Android paketi çözücüyü 60+ sn'de bitiremedi (ANR). Canary CI'da koşar ve GitHub
 * runner'larında `node` hazırdır. Script stdin'den verilir; `vm.runInThisContext` script'in
 * son ifadesinin değerini döndürür (bizim çözücü scriptimizde bu JSON metnidir).
 */
class NodeJsEvaluator(private val nodeCommand: String = "node") : JsEvaluator {
    override fun evaluate(script: String, filename: String): String? = runCatching {
        val process = ProcessBuilder(nodeCommand, "-e", WRAPPER)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        process.outputStream.use { it.write(script.toByteArray(Charsets.UTF_8)) }
        val out = process.inputStream.readBytes().toString(Charsets.UTF_8)
        val exit = process.waitFor()
        if (exit != 0) {
            System.err.println("node evaluator ($filename): süreç $exit ile çıktı")
            null
        } else {
            out.trim()
        }
    }.onFailure {
        System.err.println("node evaluator çalıştırılamadı: ${it.javaClass.simpleName}: ${it.message}")
    }.getOrNull()

    private companion object {
        const val WRAPPER = """
            const fs = require('fs');
            const vm = require('vm');
            const code = fs.readFileSync(0, 'utf8');
            const out = vm.runInThisContext(code, { filename: 'yt-solver' });
            if (out !== undefined) process.stdout.write(String(out));
        """
    }
}
