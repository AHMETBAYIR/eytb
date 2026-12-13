package dev.eytb.download

import android.content.Context
import android.os.StatFs
import android.util.Log
import dev.eytb.policy.ProfileId
import java.io.File

/**
 * İndirme kök dizininin **nerede** olduğu — ve neden orada olduğu.
 *
 * ## Karar: uygulamaya özel **harici** dizin (birincil), dahili (yedek)
 *
 * İki belge çelişiyor ve bu çelişki burada, kodun içinde kayda geçiyor:
 *
 * - **Ticket 09** (kabul kriteri): "Depolama, uygulamaya özel **harici** dizinde tutulur;
 *   depolama izni istenmez."
 * - **Araştırma §4.3** (kanıtla): `getExternalFilesDir` API 26–29'da, depolama izni olan
 *   bir dosya yöneticisi tarafından **okunabilir**; Android 11'den itibaren
 *   `MANAGE_EXTERNAL_STORAGE` bile diğer uygulamaların app-specific dizinlerine erişemez
 *   (Android 11 depolama değişikliği + `MANAGE_EXTERNAL_STORAGE` dokümanı). Yani
 *   `minSdk 26` için harici dizin, "çocuğun dosya tarayıcısına görünmez" hedefini
 *   **garanti etmez**; yalnızca dahili dizin eder.
 *
 * Bu yüzden burada bilinçli bir uzlaşma var: ticket'ın istediği yer **birincil**, ama
 * araştırmanın işaret ettiği tehlike kodda yazılı ve ikinci bir yol bırakıldı
 * ([Mode.INTERNAL]). Hiçbir depolama izni istenmiyor — iki yol da izinsiz.
 *
 * ## Dosyaların görünürlüğü hakkında dürüst cümle
 *
 * Harici app-specific dizinde duran bir MP4, Android 10 ve altında izinli bir dosya
 * yöneticisine görünür ve **kopyalanabilir**; kopyalanan MP4 her oynatıcıda oynar. İptal
 * mekanizması ([LocalPlaybackGate]) yalnızca uygulamanın içinde geçerlidir (ADR-0001
 * "İptalin dürüst sınırı"). Android 11+ cihazlarda bu yol kapalı.
 */
object AndroidDownloads {

    private const val TAG = "EytbDownloads"

    /** Kök dizin seçimi. Varsayılan [Mode.EXTERNAL]: ticket 09. */
    enum class Mode { EXTERNAL, INTERNAL }

    /**
     * `getExternalFilesDir(null)/downloads`. Dizin oluşturulamaz/yazılamazsa (nadiren:
     * birim bağlı değil, emüle depolama bozuk) dahiliye düşer ve bunu **loglar** —
     * sessiz düşüş, "indirme kayboldu" şikâyeti olarak geri döner.
     */
    fun root(context: Context, mode: Mode = Mode.EXTERNAL): File {
        if (mode == Mode.INTERNAL) return internalRoot(context)

        val external = context.getExternalFilesDir(null)
        if (external == null) {
            Log.w(TAG, "harici app-specific dizin yok, dahiliye düşülüyor")
            return internalRoot(context)
        }

        val dir = File(external, DIRECTORY)
        return if (writable(dir)) dir else {
            Log.w(TAG, "harici dizin yazılamıyor ($dir), dahiliye düşülüyor")
            internalRoot(context)
        }
    }

    /** `filesDir/downloads` — araştırmanın tercih ettiği yol (hardened). */
    fun internalRoot(context: Context): File = File(context.filesDir, DIRECTORY)

    /**
     * **Bir profilin** indirme kökü (ADR-0006): `<kök>/<profilId>`.
     *
     * İndirme profil başına ayrıdır: ayrı defter, ayrı dosyalar. Böylece "sil" ve "tümünü
     * sil" yalnız o çocuğun kopyalarına dokunur ve iki profilin aynı videoyu indirmesi tek
     * dosyayı paylaşmaz (`LibraryRoots` dosya başlığındaki gerekçe).
     *
     * Eski tek köklü dönemin indirmeleri ilk açan profile **devredilir** ([LibraryRoots]):
     * profil katmanı eklenirken mevcut indirmelerin görünmez olması sessiz veri kaybı olurdu.
     */
    fun profileRoot(
        context: Context,
        profile: ProfileId,
        mode: Mode = Mode.EXTERNAL,
    ): File = LibraryRoots.profileDirectory(root(context, mode), profile.value) { message ->
        Log.i(TAG, message)
    }

    fun freeBytes(root: File): Long = runCatching {
        val stat = StatFs(root.absolutePath)
        stat.availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    private fun writable(dir: File): Boolean =
        runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return false
            val probe = File(dir, ".yazma-testi")
            probe.writeText("1")
            probe.delete()
            true
        }.getOrDefault(false)

    /** Ticket 09 + araştırma §4.3 aynı adı kullanıyor: `downloads/`. */
    const val DIRECTORY = "downloads"
}
