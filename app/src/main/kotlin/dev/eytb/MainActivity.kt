package dev.eytb

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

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

            // **Görünüm** (ticket 17): sürümü oku ki ebeveyn bir ayarı yazdığında tema,
            // düzen ve thumbnail kalitesi **aynı karede** yeniden kurulsun (yeniden
            // başlatma istemez). `SYSTEM` sistemin gece modunu izler.
            //
            // **Açılış kapısı** (parite #15): `container` bir Compose durumu; geri yükleme
            // bitince (`StartupState.Ready`) kendiliğinden tazelenir. Bitmeden ağaç
            // çizilmiyor — çünkü defter boşken bütçe "0 dk" değil **bilinmiyor** demek,
            // ve yanlış sayıyı bir kare bile göstermek yeni bir bug olurdu.
            val app = application as EytbApplication
            val container = app.container
            if (container == null) {
                // Yükleme karesi **sayı taşımaz**. Tema seçilemiyor (ayar kutusu da
                // diskten okunuyor), o yüzden sistem temasıyla çiziliyor.
                EytbTheme(theme = AppTheme.SYSTEM, dynamicColor = false) {
                    KeepSystemBarsInverted(dark = isSystemInDarkTheme())
                    Surface(modifier = Modifier.fillMaxSize()) {
                        StartupFrame(failure = app.startupFailure)
                    }
                }
            } else {
                container.revision
                val theme = container.themeMode()
                val dark = theme.isDark(isSystemInDarkTheme())

                CompositionLocalProvider(LocalThumbnailQuality provides container.thumbnailQuality()) {
                    EytbTheme(theme = theme, dynamicColor = container.dynamicColor()) {
                        KeepSystemBarsInverted(dark = dark)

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
    }
}

/**
 * **Yükleme karesi** — arayüz çizilir, disk beklenmez.
 *
 * Bilinçli olarak hiçbir sayı yok: bütçe çipi, kalan dakika, "bugün X dk" satırı…
 * Geri yükleme bitmeden bunların hepsi **bilinmiyor**, `0` değil. Kullanıcıya bir kare
 * yanlış sayı gösterip düzeltmek, sayının kendisinden daha kötü.
 *
 * Geri yükleme düşerse aynı kare gerekçeyi yazar (fail-closed: sessiz boş defterle
 * devam etmek "bugün hiç izlemedin" diyen bir uygulama olurdu).
 */
@Composable
private fun StartupFrame(failure: Throwable?) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (failure == null) {
            CircularProgressIndicator()
        } else {
            Text(
                text = "Uygulama açılamadı.\n" + (failure.message ?: failure.javaClass.simpleName),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp),
            )
        }
    }
}

/**
 * Pencere arka planı + sistem çubuğu ikonları temayı izler (ticket 17, risk R3).
 *
 * Neden gerekli: platform teması `android:Theme.Material.Light.NoActionBar`
 * (`res/values/themes.xml`), `enableEdgeToEdge` yok ve çubuk görünümü hiç ayarlanmıyordu.
 * Koyu içerik + açık pencere arka planı = **soğuk açılışta beyaz kare** ve açık temaya göre
 * çizilmiş durum çubuğu ikonları (koyu zeminde kaybolur).
 *
 * Desen `EytbPlayerScreen`'deki `KeepScreenOnImmersive`'den: düz platform API'leri,
 * `WindowCompat` için yeni bağımlılık **gerekmiyor** (repo çizgisi: eytb'ye yardımcı
 * kütüphane eklenmez). Pencere arka planı da boyanıyor: `Surface` çizilene kadar görünen
 * şey odur.
 */
@Composable
private fun KeepSystemBarsInverted(dark: Boolean) {
    val background = MaterialTheme.colorScheme.background
    val window = (LocalContext.current as? Activity)?.window

    LaunchedEffect(dark, background, window) {
        if (window == null) return@LaunchedEffect
        window.setBackgroundDrawable(ColorDrawable(background.toArgb()))

        // Açık zeminde **koyu** ikon (LIGHT_* bayrakları "zemin açık" demek), koyu zeminde
        // bayrak yok = açık ikon. Bayrak adı tersine okunuyor; karıştırmamak için tek satır.
        val lightIcons = !dark
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                if (lightIcons) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            )
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                if (lightIcons) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }
    }
}
