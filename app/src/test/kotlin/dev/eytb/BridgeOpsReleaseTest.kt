package dev.eytb

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * **Köprünün yeni op'ları release'te yok** (`crash` · `diagnostics` · `probe` — ticket 70, 74,
 * 76) — iddia yorumla değil, **kaynak kümeleriyle** kanıtlanıyor; `UiOpReleaseTest` ve
 * `OfflineReleaseTest` ile aynı gerekçe: "APK'da yok" cümlesi, biri debug dosyasını `main`'e
 * taşıdığında **sessizce** yanlış olur. Onu yalnız bir APK'yı açıp aramak yakalar; bekçi
 * burada. (APK düzeyinde bir kez el ile ölçüldü: debug 5 `dev.eytb.debug` sınıfı taşıyor,
 * release 0.)
 *
 * `crash` özellikle hassas. Op, redaksiyonun cihazda kanıtlanması için içine **sentinel
 * sırlar** (googlevideo URL'si, video kimliği, kanal kimliği, e-posta, dosya yolu) gömülü
 * bir istisna **bilerek** fırlatır. O tetikleyici release'e sızsaydı uygulama, kendi çökme
 * dosyasına sahte "sır" yazdırılabilen bir kod taşırdı.
 *
 * Dört şey korunuyor:
 * 1. üç op'un dispatcher satırı yalnız `app/src/debug` köprüsünde;
 * 2. `main`/`release` **hiçbir yerde** `"op"` ekstrasını okumaz — ikinci bir köprü açılamaz;
 * 3. kasıtlı çökmenin sırları `main`/`release`'de yok;
 * 4. köprü **yalnız** debug manifest'inde, `android.permission.DUMP` ile korunuyor ve
 *    `main` manifest'inde izi yok. İzin satırı silinirse köprü cihazdaki her uygulamaya
 *    yeniden açılır (ticket 70) — bunu başka hiçbir test tutmuyordu.
 *
 * Kırmızıysa: biri köprü kodunu ya da manifest girdisini `main`'e taşımış ya da izni
 * kaldırmış demektir. "Geçici" diye genişletilmez; önce ne olduğu anlaşılır.
 */
class BridgeOpsReleaseTest {

    private val app = File(repoRoot(), "app/src")
    private val kopru = app.resolve("debug/kotlin/dev/eytb/debug/DebugBridge.kt")

    /** 70 sonrası eklenen op'lar. `ui` ve `offline` kendi testlerinde korunuyor.
     *  `po` (0.9.1) WebPO token kanıtı: token üretimi + süre ölçümü, yalnız debug. */
    private val yeniOplar = listOf("\"crash\" ->", "\"diagnostics\" ->", "\"probe\" ->", "\"po\" ->")

    /** Köprünün kasıtlı çökme dizesindeki sırlar — `:crash` sentinel testleriyle aynı aile. */
    private val sentineller = listOf("SENTINEL-ID", "SENTINEL-SIG44", "SENTINEL@example.com")

    @Test
    fun `crash diagnostics probe oplari yalniz debug koprusunde`() {
        assertTrue(kopru.isFile, "debug köprüsü beklenen yerde değil: $kopru")
        val debugMetni = kopru.readText()
        // Kontrol: aynı literal debug'da **var** — yani aşağıdaki yokluk iddiası boş değil.
        yeniOplar.forEach { assertTrue(it in debugMetni, "debug köprüsünde op olmalıydı: $it") }

        releaseeGirenKaynaklar().forEach { dosya ->
            val metin = dosya.readText()
            yeniOplar.forEach { op ->
                assertFalse(op in metin, "release/main'de köprü op dispatcher'ı olmamalı ($op): $dosya")
            }
        }
    }

    @Test
    fun `main ve release ikinci bir kopru acamaz`() {
        // Kontrol: köprü `"op"` ekstrasını okuyor.
        assertTrue("\"op\"" in kopru.readText(), "debug köprüsü op ekstrasını okumalıydı")

        // `"op"` literali main/release'de hiçbir yerde geçmemeli (ekstra adı da değil,
        // JSON anahtarı da değil). Bir gün geçerse ya ikinci bir köprü açılmıştır ya da
        // köprüye gidecek bir yol eklenmiştir — ikisi de bilinçli karar ister; o zaman bu
        // test **görülerek** güncellenir, sessizce genişletilmez.
        releaseeGirenKaynaklar().forEach { dosya ->
            assertFalse("\"op\"" in dosya.readText(), "release/main'de köprü ekstrası okunmamalı: $dosya")
        }
    }

    @Test
    fun `kasitli cokmenin sirleri main ve release icinde yok`() {
        val debugMetni = kopru.readText()
        // Kontrol: tetikleyici debug'da VAR ve sırları taşıyor.
        sentineller.forEach { assertTrue(it in debugMetni, "debug köprüsünde sentinel olmalıydı: $it") }

        releaseeGirenKaynaklar().forEach { dosya ->
            val metin = dosya.readText()
            sentineller.forEach { s ->
                assertFalse(s in metin, "kasıtlı çökmenin sırları release'e sızmamalı ($s): $dosya")
            }
        }
    }

    @Test
    fun `kopru yalniz debug manifestinde ve DUMP izniyle`() {
        val debug = app.resolve("debug/AndroidManifest.xml").readText()
        val receiver = Regex("<receiver\\b[^>]*>").find(debug)?.value
            ?: fail("debug manifest'inde receiver yok — köprü başka yere mi taşındı?")
        assertTrue("dev.eytb.debug.DebugBridge" in receiver, "receiver DebugBridge olmalı: $receiver")
        assertTrue(
            "android:permission=\"android.permission.DUMP\"" in receiver,
            "köprü DUMP izniyle korunmalı (ticket 70); izin kalkarsa cihazdaki her uygulama " +
                "op gönderebilir: $receiver",
        )
        val probe = Regex("<activity\\b[^>]*>").findAll(debug).map { it.value }
            .firstOrNull { "ProbeActivity" in it }
            ?: fail("debug manifest'inde ProbeActivity yok")
        assertTrue("android:exported=\"false\"" in probe, "ProbeActivity dışa kapalı olmalı: $probe")

        val main = app.resolve("main/AndroidManifest.xml").readText()
        listOf("<receiver", "DebugBridge", "ProbeActivity", "dev.eytb.DEBUG", "android.permission.DUMP")
            .forEach { assertFalse(it in main, "main manifest'inde köprü izi olmamalı: $it") }
    }

    /** Release'e giren her şey: `main` + `release` kaynak kümeleri. `debug` girmiyor. */
    private fun releaseeGirenKaynaklar(): List<File> =
        listOf("main", "release").flatMap { kaynaklar(app.resolve(it)) }.also {
            assertTrue(it.size > 20, "main/release kaynakları bulunamadı (${it.size} dosya)")
        }

    private fun kaynaklar(dizin: File): List<File> =
        dizin.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    /** Gradle testleri `app/` dizininden koşar; kökü yukarı yürüyerek bul. */
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "settings.gradle.kts").isFile) dir = dir.parentFile
        return dir ?: error("repo kökü bulunamadı (settings.gradle.kts)")
    }
}
