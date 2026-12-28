package dev.eytb

import android.app.Application

/**
 * Test uygulaması — **sadece** Robolectric/JVM testleri için (`robolectric.properties`).
 *
 * Gerçek `EytbApplication` açılışta disk/defter/saat geri yüklemesi ve `CrashRecorder` kurar;
 * UI testleri yalnız composable'ları çizmek istiyor. Boş `Application`, ürün koduna dokunmadan
 * o ekranın saf görünümden önceki state'i (tema, metinler, tıklama) sınar.
 */
class EytbTestApplication : Application()
