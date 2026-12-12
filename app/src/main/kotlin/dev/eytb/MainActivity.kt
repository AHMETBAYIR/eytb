package dev.eytb

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize

/**
 * Tek etkinlik, iki durak: feed ve oynatıcı.
 *
 * Navigasyon kütüphanesi bilinçli olarak yok — v1'de iki ekran var ve üçüncü bir
 * gezinme yolu (deep link, bildirim) **aynı kapıdan geçmek zorunda** olduğu için
 * bunun tek bir yerde, açıkça yazılı olması isteniyor (ADR-0001).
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
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EytbApp(container)
                }
            }
        }
    }
}

@Composable
private fun EytbApp(container: AppContainer) {
    EytbRoot(container)
}
