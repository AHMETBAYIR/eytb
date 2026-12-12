package dev.eytb

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Süreç ömürlü bağımlılık grafiği.
 *
 * `PlaybackService` sistem tarafından kurulduğu için ona kurucu argüman geçilemez;
 * servis içerik kaynağını `PlaybackRuntime` üzerinden okur. `Application.onCreate`
 * her süreçte, servisten **önce** çalışır, dolayısıyla kurulum sırası garantidir.
 *
 * ## Neden `ProcessLifecycleOwner`, `Activity` geri çağrıları değil
 *
 * **Ebeveyn modu**'nun yeniden kilitlenmesi "uygulama arka plana düştü mü" sorusuna
 * dayanır. `ProcessLifecycleOwner` **etkinliklerin** bileşimidir: arka planda çalan
 * oynatma servisi `ON_STOP`'u geciktirmez, dolayısıyla müzik devam ederken arayüz
 * ebeveyn modunda açık kalamaz (ticket-04 §4).
 *
 * Süreç öldürülürse buradaki hiçbir şey gerekmez: kilit durumu diske yazılmıyor,
 * doğuştan kilitli.
 */
class EytbApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    container.session.onProcessStart()
                }

                override fun onStop(owner: LifecycleOwner) {
                    container.session.onProcessStop()
                }
            },
        )
    }
}
