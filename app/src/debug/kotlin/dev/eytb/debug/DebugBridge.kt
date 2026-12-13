package dev.eytb.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.eytb.AppContainer
import dev.eytb.EytbApplication
import dev.eytb.policy.Minutes
import java.io.File

/**
 * **DEBUG ONLY — release'te yok.**
 *
 * Cihazda doğrulamayı tap'ten kurtaran köprü. Sorun şuydu: bir agent bir sayının doğru
 * olduğunu kanıtlamak için uygulamayı açıp düğmelere dokunuyor, koordinat ıskalıyor,
 * ekranı yeniden okuyor, tekrar deniyor — 41 araç çağrısı, tek bir sayı için.
 *
 * Buradan sonra doğrulama iki komut:
 * ```
 * adb shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump
 * adb shell cat /storage/emulated/0/Android/data/dev.eytb/files/debug/state.json
 * ```
 *
 * **`-n` (açık bileşen) zorunlu.** Cihazda ölçüldü (Android 16): yalnız aksiyonla gönderilen
 * örtük broadcast kuyruğa giriyor ama alıcıya **teslim edilmiyor** (`Enqueued … : 0`).
 * Açık bileşen verildiğinde anında çalışıyor. Bu aynı zamanda filtre eşleşmesine bağımlı
 * olmadığı için daha sağlam.
 *
 * **Taze kurulumdan sonra** uygulama "stopped" durumundadır ve hiçbir broadcast almaz;
 * ya bir kez açılmalı ya da `--include-stopped-packages` verilmelidir. Force-stop testinin
 * doğru sırası: `dump` → `am force-stop` → bir kez aç → `dump` → iki sayıyı karşılaştır.
 *
 * `dump` yan etkisizdir. Süreç ayakta değilse Android onu **başlatır**, yani çıktı
 * "açılışta geri yükleme"yi de kanıtlar — force-stop testinin ihtiyacı tam olarak bu.
 *
 * Neden burada, `app/src/main`'da değil: bu dosya yalnız `debug` varyantında derlenir,
 * dolayısıyla release APK'sında **hiçbir dışa açık yüzey** kalmaz. `exported="true"`
 * yalnız debug manifestinde tanımlı.
 */
class DebugBridge : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // İkinci bir `BuildConfig.DEBUG` kapısı yok ve gerekmiyor: bu sınıf yalnız
        // `debug` kaynak setinde derleniyor ve receiver yalnız `app/src/debug`
        // manifestinde tanımlı. Release APK'sında ne sınıf ne de niyet filtresi var.
        if (intent.action != ACTION) return

        val app = context.applicationContext as? EytbApplication ?: return
        val container = app.container

        try {
            when (intent.getStringExtra("op")?.lowercase()) {
                "dump" -> respond(context, container, dump(container))
                "budget" -> {
                    val raw = intent.getStringExtra("value")
                    val minutes = raw?.toLongOrNull()
                    container.store.saveBudget(minutes?.let(::Minutes))
                    respond(context, container, dump(container, note = "budget=$raw"))
                }
                "lock" -> {
                    // Arayüzün tek yolunu kullan: `unlocked` setter'ı private.
                    container.session.lock()
                    respond(context, container, dump(container, note = "locked"))
                }
                // "unlock" YOK: kilit yalnız PIN ile açılır. Test köprüsünün
                // güvenlik sınırını delmesi, köprünün kendisini riske atardı.
                "flush" -> {
                    container.flushBudget("debug")
                    respond(context, container, dump(container, note = "flushed"))
                }
                else -> respond(
                    context,
                    container,
                    "{\"error\":\"bilinmeyen op\",\"ops\":[\"dump\",\"budget\",\"lock\",\"unlock\",\"flush\"]}",
                )
            }
        } catch (e: Throwable) {
            respond(context, container, "{\"error\":\"${esc(e.message ?: e::class.simpleName ?: "bilinmeyen")}\"}")
        }
    }

    /** JSON'u hem logcat'e hem dosyaya yazar; dosya `adb shell cat` ile tek komutta okunur. */
    private fun respond(context: Context, container: AppContainer, json: String) {
        Log.i(TAG, json)
        val dir = context.getExternalFilesDir("debug")
        val wrote = runCatching {
            dir?.mkdirs()
            val file = File(dir, "state.json")
            file.writeText(json)
            file.absolutePath
        }.getOrNull()
        Log.i(TAG, "yazıldı: ${wrote ?: "(dış depolama yok)"}")
    }

    private fun dump(container: AppContainer, note: String? = null): String {
        val usage = container.usageToday()
        val budget = usage.budget
        val remaining = budget?.let { Minutes((it.value - usage.total.value).coerceAtLeast(0)) }
        val window = container.store.window()
        val allow = container.allowlist()

        val perChannel = usage.perChannel.entries.joinToString(",") { (id, min) ->
            "\"${esc(container.channelName(id) ?: id.value)}\":${min.value}"
        }

        return buildString {
            append("{")
            append("\"app\":\"eytb\",\"debug\":true,")
            append("\"usage\":{")
            append("\"total\":${usage.total.value},")
            append("\"remaining\":${remaining?.value ?: "null"},")
            append("\"budget\":${budget?.value ?: "null"},")
            append("\"cycleStart\":\"${usage.cycleStart ?: "-"}\",")
            append("\"perChannel\":{$perChannel}")
            append("},")
            append("\"session\":{")
            append("\"parentUnlocked\":${container.session.unlocked},")
            append("\"lockReason\":\"${container.lockReason ?: "-"}\",")
            append("\"failedPinAttempts\":${container.session.failedCount()}")
            append("},")
            append("\"config\":{")
            append("\"allowlist\":[${allow.joinToString(",") { "\"${esc(it.value)}\"" }}],")
            append("\"window\":")
            if (window == null) append("null")
            else append("{\"start\":\"${window.start}\",\"end\":\"${window.end}\"}")
            append("},")
            append("\"clock\":{")
            append("\"trusted\":\"${container.clock.tick().instant}\",")
            append("\"anchorBoot\":${container.clock.anchor().bootCount}")
            append("}")
            if (note != null) append(",\"note\":\"${esc(note)}\"")
            append("}")
        }
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")

    private companion object {
        const val ACTION = "dev.eytb.DEBUG"
        const val TAG = "EytbDebug"
    }
}
