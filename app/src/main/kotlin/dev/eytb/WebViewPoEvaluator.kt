package dev.eytb

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONTokener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * WebPO BotGuard adımları için **oturum boyunca yaşayan** WebView değerlendiricisi.
 *
 * `WebViewJsEvaluator`'dan (nsig, her çağrıda yeni WebView) ayrıdır: BotGuard akışında
 * `interpreterJavascript` + `vm.a(program, …)` ile kurulan VM ve `webPoSignalOutput`
 * (minter fonksiyonu) **aynı sayfada** kalmalıdır; `Create`/`GenerateIT` HTTP adımları
 * arasında JS durumu kaybolmamalıdır. Bu yüzden ilk `evaluate` çağrısında bir WebView
 * kurulur, ikinci çağrı (mint) aynı WebView'da çalışır, sonra [close] ile yok edilir.
 *
 * `evaluateJavascript` Promise döndürmeyi beklemez: script bir async IIFE çalıştırır,
 * sonucu `window.__eytbDone/__eytbValue`e yazar; ana thread'de kısa aralıklarla yoklanır.
 * Çağıran arka plan iş parçacığı `CountDownLatch` ile bekler (ana thread'den çağrılırsa
 * kilitlenmemek için `null`). Hata/timeout → `null`; token değerleri loglanmaz.
 */
class WebViewPoEvaluator(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var pageLoaded = false

    /**
     * WebView motorunun kendi UA'sı (`wv` işareti atılmış). Sayfa challenge'ı bu motorla
     * çalıştırıldığı için ana sayfa GET'i, interpreter GET'i ve WAA POST'ları **aynı** UA'yı
     * taşımalı (Flow `PoTokenWebView.webViewUserAgent`). Main thread'e post edip bekler.
     */
    val userAgent: String by lazy {
        val computed =
            if (Looper.myLooper() == Looper.getMainLooper()) {
                computeUserAgent()
            } else {
                val latch = CountDownLatch(1)
                val ref = AtomicReference(DEFAULT_USER_AGENT)
                main.post {
                    ref.set(computeUserAgent())
                    latch.countDown()
                }
                runCatching { latch.await(2, TimeUnit.SECONDS) }
                ref.get()
            }
        computed
    }

    private fun computeUserAgent(): String =
        runCatching {
            WebSettings.getDefaultUserAgent(context.applicationContext).replace("; wv", "")
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT

    @Synchronized
    fun evaluate(script: String, filename: String): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "ana iş parçacığında PO JS çalıştırılamaz: $filename")
            return null
        }
        val started = System.currentTimeMillis()
        val deadlineMs = started + TIMEOUT_MS
        val finished = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>(null)
        val error = AtomicReference<String?>(null)

        fun complete(value: String?, err: String?) {
            if (!finished.compareAndSet(false, true)) return
            result.set(value)
            error.set(err)
            latch.countDown()
        }

        main.post {
            try {
                val existing = webView
                if (existing == null) {
                    val view = createWebView()
                    webView = view
                    pageLoaded = false
                    view.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(v: WebView, url: String) {
                            if (webView !== v) return
                            pageLoaded = true
                            runScript(v, script, deadlineMs, finished, ::complete)
                        }

                        override fun onReceivedError(
                            v: WebView,
                            request: android.webkit.WebResourceRequest,
                            error: android.webkit.WebResourceError,
                        ) {
                            if (webView === v) complete(null, "page error")
                        }
                    }
                    view.loadDataWithBaseURL(
                        BASE_URL,
                        "<!doctype html><html><body></body></html>",
                        "text/html",
                        "utf-8",
                        null,
                    )
                } else if (pageLoaded) {
                    runScript(existing, script, deadlineMs, finished, ::complete)
                } else {
                    complete(null, "page not loaded")
                }
            } catch (t: Throwable) {
                complete(null, "webview setup: ${t.javaClass.simpleName}")
            }
        }

        val done = runCatching { latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!done) {
            finished.set(true)
            Log.w(TAG, "webview PO: ZAMAN AŞIMI ($filename)")
            close()
        } else {
            error.get()?.let { Log.w(TAG, "webview PO hata ($filename): $it") }
        }
        Log.i(
            TAG,
            "webview PO $filename: ${script.length} B → ${System.currentTimeMillis() - started} ms " +
                "(bitti=$done, sonuç=${if (result.get() != null) "var" else "yok"})",
        )
        return if (done) result.get() else null
    }

    @Synchronized
    fun close() {
        main.post {
            val view = webView
            webView = null
            pageLoaded = false
            if (view != null) {
                runCatching {
                    view.removeAllViews()
                    view.destroy()
                }
            }
        }
    }

    private fun createWebView(): WebView {
        val view = WebView(context)
        view.settings.javaScriptEnabled = true
        view.settings.userAgentString = userAgent
        view.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                // BotGuard/minter çıktısı token içerebilir: mesaj gövdesi loglanmaz.
                Log.i(TAG, "console[${m.messageLevel()}] (${m.message()?.length ?: 0} B)")
                return true
            }
        }
        return view
    }

    private fun runScript(
        view: WebView,
        script: String,
        deadlineMs: Long,
        finished: AtomicBoolean,
        complete: (String?, String?) -> Unit,
    ) {
        val quoted = quoteJs(script)
        val wrapper = """
            (function() {
              try {
                window.__eytbDone = false;
                window.__eytbOk = false;
                window.__eytbValue = '';
                Promise.resolve(eval($quoted)).then(function(r) {
                  window.__eytbValue = (typeof r === 'string') ? r : String(r);
                  window.__eytbOk = true;
                  window.__eytbDone = true;
                }, function(e) {
                  window.__eytbValue = String(e && e.message ? e.message : e).slice(0, 200);
                  window.__eytbOk = false;
                  window.__eytbDone = true;
                });
              } catch (e) {
                window.__eytbValue = String(e && e.message ? e.message : e).slice(0, 200);
                window.__eytbOk = false;
                window.__eytbDone = true;
              }
            })();
        """.trimIndent()
        try {
            view.evaluateJavascript(wrapper) {
                poll(view, deadlineMs, finished, complete)
            }
        } catch (t: Throwable) {
            complete(null, "evaluate: ${t.javaClass.simpleName}")
        }
    }

    private fun poll(
        view: WebView,
        deadlineMs: Long,
        finished: AtomicBoolean,
        complete: (String?, String?) -> Unit,
    ) {
        if (finished.get()) return
        if (System.currentTimeMillis() > deadlineMs) {
            complete(null, "js timeout")
            return
        }
        try {
            view.evaluateJavascript(POLL_EXPRESSION) { encoded ->
                if (finished.get()) return@evaluateJavascript
                val decoded = decode(encoded)
                when {
                    decoded == null -> main.postDelayed(
                        { poll(view, deadlineMs, finished, complete) },
                        POLL_INTERVAL_MS,
                    )
                    decoded.startsWith("V:") -> complete(decoded.substring(2), null)
                    decoded.startsWith("E:") -> complete(null, decoded.substring(2))
                    else -> complete(null, "unexpected js result")
                }
            }
        } catch (t: Throwable) {
            complete(null, "poll: ${t.javaClass.simpleName}")
        }
    }

    /** `evaluateJavascript` sonucu JSON kodlu gelir; dizgiyse tırnaklarından çözülür. */
    private fun decode(encoded: String?): String? {
        if (encoded == null || encoded == "null") return null
        return runCatching { JSONTokener(encoded).nextValue() as? String }.getOrNull()
    }

    private fun quoteJs(script: String): String = buildString(script.length + 16) {
        append('"')
        for (ch in script) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> {
                    if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
                }
            }
        }
        append('"')
    }

    private companion object {
        const val TAG = "EytbPo"
        const val BASE_URL = "https://www.youtube.com/"
        const val TIMEOUT_MS = 30_000L
        const val POLL_INTERVAL_MS = 50L
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3"

        const val POLL_EXPRESSION =
            "(window.__eytbDone ? (window.__eytbOk ? 'V:' + window.__eytbValue : 'E:' + window.__eytbValue) : null)"
    }
}
