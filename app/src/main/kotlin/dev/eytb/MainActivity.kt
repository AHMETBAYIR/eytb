package dev.eytb

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Tek etkinlik, dört durak (bkz. [EytbRoot]).
 *
 * Navigasyon kütüphanesi bilinçli olarak yok — üçüncü bir gezinme yolu (deep link,
 * bildirim) **aynı kapıdan geçmek zorunda** olduğu için bunun tek bir yerde, açıkça
 * yazılı olması isteniyor (ADR-0001).
 */
class MainActivity : ComponentActivity() {

    /**
     * API 33+: izin verilmezse oynatma sürer ama **bildirim görünmez** — arka plan
     * oynatma sessizce "çalışmıyor" gibi görünür (ticket-07 §2.3). Bu yüzden ilk
     * oynatmadan önce isteniyor; reddedilirse oynatma yine çalışır.
     */
    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* sonuç kritik değil */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val container = (application as EytbApplication).container

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            // PIN ekranı görünürken pencere `FLAG_SECURE` (ticket-04 §5.2): ekran
            // görüntüsü, Recents kopyası ve uzaktan görüntü PIN tuşlarını yakalayamasın.
            // Çocuk modunda bayrak kapalı — orada ekran görüntüsü alınabilir kalmalı.
            //
            // `LaunchedEffect`, `SideEffect` değil: `SideEffect` gövdesi kompozisyon
            // kapsamı dışında olduğu için `pinVisible` okuması izlenmiyordu ve bayrak
            // hiçbir zaman uygulanmıyordu (cihazda seyredildi).
            //
            // Cihaz notu (2026-12-12, emülatör): bu imaj `addFlags(FLAG_SECURE)`'ı
            // sessizce atıyor — aynı yerde verilen `FLAG_KEEP_SCREEN_ON` kalıyor,
            // SECURE kalmıyor (`dumpsys window` → `fl=` listesinde yok, `screencap`
            // PIN ekranını yakalıyor). Kod yolu log ile doğrulandı; stok cihazda
            // bayrağın `fl=SECURE` olarak görünmesi beklenir.
            var pinVisible by remember { mutableStateOf(false) }
            val activityWindow = window
            LaunchedEffect(pinVisible) {
                if (pinVisible) {
                    activityWindow.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    activityWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Sürümü oku: ebeveyn "Görünüm" anahtarını çevirdiğinde tema yeniden kurulur.
            container.revision
            EytbTheme(dynamicColor = container.dynamicColor()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EytbRoot(
                        container = container,
                        onPinScreenVisible = { pinVisible = it },
                    )
                }
            }
        }
    }
}
