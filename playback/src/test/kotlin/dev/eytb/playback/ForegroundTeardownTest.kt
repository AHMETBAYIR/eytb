package dev.eytb.playback

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Denetim `lifecycle.md` #4 — **servis ölürken ön plan bildirimi kalkmalı.**
 *
 * Neden bir kaynak bekçisi: `PlaybackService` bir Android `Service` ve bu modülde Robolectric
 * yok (bilinçli: tüm kararlar saf sınıflara taşınıyor). Bu bulgu tam olarak *var olmayan bir
 * satır* olduğu için (`onDestroy`'da `stopForeground` yoktu) davranış testiyle değil,
 * gövdenin kendisiyle kilitleniyor: `ACTION_STOP` dışındaki her ölüm yolu — `stopSelf()`,
 * Media3'ün `onTaskRemoved` varsayılanı, sistem geri kazanımı — bildirimi sahipsiz bırakıyordu.
 * İki upstream (NewPipe `PlayerService.cleanup()`, LibreTube `AbstractPlayerService.onDestroy`)
 * "her ihtimale karşı" temizliği tam buraya koyuyor.
 */
class ForegroundTeardownTest {

    @Test
    fun `servis olurken bildirim kalkar`() {
        val govde = onDestroyGovdesi(kaynak("playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt"))

        val stop = govde.indexOf("stopForeground(STOP_FOREGROUND_REMOVE)")
        assertTrue(
            stop >= 0,
            "onDestroy ön plan bildirimini kaldırmıyor: bildirim sahipsiz kalır (lifecycle.md #4)",
        )

        // Sıra da sözleşmenin parçası: bildirim, oynatıcı/oturum bırakılmadan **önce** kalkar.
        listOf("session?.release()", "player?.release()").forEach { birakma ->
            val at = govde.indexOf(birakma)
            assertTrue(at >= 0, "onDestroy beklenen bırakma satırını içermiyor: $birakma")
            assertTrue(stop < at, "stopForeground, `$birakma` satırından sonra: arada ölürse bildirim kalır")
        }
    }

    /** `override fun onDestroy()` gövdesi, süslü parantez sayarak çıkarılır. */
    private fun onDestroyGovdesi(metin: String): String {
        val imza = metin.indexOf("override fun onDestroy()")
        assertTrue(imza >= 0, "onDestroy bulunamadı")
        val acilis = metin.indexOf('{', imza)
        assertTrue(acilis >= 0, "onDestroy gövdesi yok")
        var derinlik = 0
        for (i in acilis until metin.length) {
            when (metin[i]) {
                '{' -> derinlik++
                '}' -> {
                    derinlik--
                    if (derinlik == 0) return metin.substring(acilis, i + 1)
                }
            }
        }
        error("onDestroy gövdesi kapanmadı")
    }

    /** Gradle testleri modül dizininden koşar; kök `settings.gradle.kts` ile bulunur. */
    private fun kaynak(goreli: String): String {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        val dosya = dir?.let { File(it, goreli) } ?: File(goreli)
        assertTrue(dosya.isFile, "kaynak bulunamadı: ${dosya.absolutePath}")
        return dosya.readText()
    }
}
