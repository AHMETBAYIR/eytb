package dev.eytb

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.eytb.data.JsEvaluator
import org.json.JSONTokener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * [JsEvaluator]'ün Android (WebView/V8) uygulaması — `:data-extractor`'ın n-sig (nsig)
 * çözücüsü (`YoutubeNsigSolver`) yt-dlp-ejs scriptlerini burada çalıştırır.
 *
 * ## Neden WebView
 * YouTube player JS'i 2 MB ve `class`/`?.`/`??` (ES2020) kullanıyor.
 * - Extractor'ın Rhino'su `class` sözdizimini kaldıramıyor
 *   ("identifier is a reserved word: class").
 * - İki QuickJS Android paketi denendi (`taoweiji:1.4.6`, `dokar3:1.0.0-alpha13`): ikisi de
 *   ejs çözücüsünün meriyah tabanlı ön işlemesini 60+ sn'de bitiremedi (ANR); aynı script
 *   Termux'taki `qjs` (quickjs-ng 0.18) ile 2,8 sn, node ile 0,8 sn.
 * - WebView'da V8 çalışır: aynı script cihazda ~1-3 sn. Ek bağımlılık yoktur (Android'in
 *   kendi bileşeni).
 *
 * `evaluateJavascript` asenkron ve ana iş parçacığına bağlı; çağıran arka plan iş parçacığı
 * `CountDownLatch` ile bekler. Çağrı ana iş parçacığından gelirse kilitlenmemek için `null`
 * döner (çağıranlar zaten arka planda çalışır). Her çağrıda yeni bir WebView kurulur,
 * boş sayfa yüklenir, script çalıştırılır ve WebView yok edilir. Hata/timeout → `null`
 * (yedek yol başarısız olur, `SignInRequired` kartı korunur).
 */
class WebViewJsEvaluator(private val context: Context) : JsEvaluator {

    override fun evaluate(script: String, filename: String): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "ana iş parçacığında JS çalıştırılamaz (kilitlenir) — yedek atlanıyor: $filename")
            return null
        }
        val started = System.currentTimeMillis()
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>(null)
        val webViewRef = AtomicReference<WebView?>(null)
        val main = Handler(Looper.getMainLooper())

        main.post {
            try {
                val view = WebView(context)
                webViewRef.set(view)
                view.settings.javaScriptEnabled = true
                view.webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                        Log.i(TAG, "console[${m.messageLevel()}]: ${m.message()?.take(180)}")
                        return true
                    }
                }
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView, url: String) {
                        try {
                            v.evaluateJavascript(script) { encoded ->
                                result.set(decode(encoded))
                                latch.countDown()
                            }
                        } catch (t: Throwable) {
                            Log.w(TAG, "evaluateJavascript: ${t.javaClass.simpleName}: ${t.message?.take(140)}")
                            latch.countDown()
                        }
                    }
                }
                view.loadDataWithBaseURL(
                    "https://www.youtube.com/",
                    "<!doctype html><html><body></body></html>",
                    "text/html",
                    "utf-8",
                    null,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "WebView kurulamadı: ${t.javaClass.simpleName}: ${t.message?.take(140)}")
                latch.countDown()
            }
        }

        val finished = runCatching { latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!finished) Log.w(TAG, "webview: ZAMAN AŞIMI ($filename)")
        val out = if (finished) result.get() else null
        main.post { runCatching { webViewRef.get()?.destroy() } }
        Log.i(
            TAG,
            "webview $filename: ${script.length} B → ${System.currentTimeMillis() - started} ms " +
                "(bitti=$finished, çıktı=${out?.length ?: -1} B)",
        )
        return out
    }

    /** `evaluateJavascript` sonucu JSON kodlu gelir: sonuç bir dizgiyse tırnaklarından çözülür. */
    private fun decode(encoded: String?): String? {
        if (encoded == null || encoded == "null") return null
        return runCatching { JSONTokener(encoded).nextValue() as? String }.getOrNull()
    }

    private companion object {
        const val TAG = "EytbJs"
        const val TIMEOUT_MS = 45_000L
    }
}
