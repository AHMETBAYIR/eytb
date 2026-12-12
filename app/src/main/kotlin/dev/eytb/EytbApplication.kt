package dev.eytb

import android.app.Application

/**
 * Süreç ömürlü bağımlılık grafiği.
 *
 * `PlaybackService` sistem tarafından kurulduğu için ona kurucu argüman geçilemez;
 * servis içerik kaynağını `PlaybackRuntime` üzerinden okur. `Application.onCreate`
 * her süreçte, servisten **önce** çalışır, dolayısıyla kurulum sırası garantidir.
 */
class EytbApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
