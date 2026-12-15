package dev.eytb.download

import dev.eytb.policy.LogRef

import java.io.File

/**
 * İndirme kökünün **profil** katmanı (ADR-0006) — ve tek seferlik taşıma.
 *
 * ## Neden dizin, neden kayıtta `profileId` değil
 *
 * "İndirme bir profile aittir" iki biçimde ifade edilebilir: kayda bir `profileId` sütunu
 * eklemek ya da profilin kendi kökünü vermek. İkincisi seçildi, çünkü dosya adı **video
 * kimliğidir** (`<videoId>.mp4`): iki profil aynı videoyu indirseydi tek dosyayı paylaşırlardı —
 * birinin "sil"i diğerinin satırını oynatılamaz bırakırdı. Ayrı kök, ayrı defter, ayrı
 * `.part`: "sil" ve "tümünü sil" yalnız kendi profiline dokunur.
 *
 * Dosya düzeni:
 *
 * ```
 * <indirme kökü>/<profilId>/.kitap.tsv
 * <indirme kökü>/<profilId>/<videoId>.mp4
 * <indirme kökü>/<profilId>/.tmp/<videoId>.<n>*.part
 * ```
 *
 * ## Tek seferlik taşıma (sessiz veri kaybı yok)
 *
 * Ticket 27'den önce tek kök vardı (`<indirme kökü>/.kitap.tsv`). Profil katmanı eklenirken
 * eski indirmeleri görünmez bırakmak, ADR-0006'nın "mevcut kurulum devredilir" kuralını
 * delmek olurdu. Bu yüzden: bir profil dizini **kendi defterine sahip değilse** ve kökte
 * eski defter duruyorsa, kökteki dosyalar o profile **taşınır**. Taşıma bir kez olur
 * (defter taşındığı anda kökte defter kalmaz), yani ikinci profil boş başlar.
 *
 * Taşıma **başarısızsa** dosya yerinde bırakılır ve `log`'a yazılır: silmek, "taşıdım"
 * derken veri kaybetmek olurdu.
 *
 * Android'e bakan tek şey kökün nerede olduğu ([AndroidDownloads]); burada yalnız `File`
 * var, böylece tamamı JVM testinde kanıtlanır (`LibraryRootsTest`).
 */
object LibraryRoots {

    /** Bir profilin kütüphane kökü; gerekirse eski tek köklü dönemi devralır. */
    fun profileDirectory(
        base: File,
        profileId: String,
        log: (String) -> Unit = {},
    ): File {
        // Profil kimliği diskten gelen bir değer: yol ayırıcısı içeren bir kimlik
        // (`../`) kök dışına yazmaya yol açardı. Sessizce kırpmak yerine reddediliyor.
        require(profileId.isNotBlank()) { "profil kimliği boş" }
        require(!profileId.contains('/') && !profileId.contains('\\')) {
            "profil kimliği yol ayırıcısı içeriyor: $profileId"
        }

        val dir = File(base, profileId)
        if (!dir.isDirectory && !dir.mkdirs()) {
            // Yazılamayan dizin: hattı burada patlatmak, dosyaların kökte karışmasından iyidir.
            error("profil indirme dizini oluşturulamadı: $dir")
        }
        adoptLegacy(base, dir, log)
        return dir
    }

    private fun adoptLegacy(
        base: File,
        dir: File,
        log: (String) -> Unit,
    ) {
        if (File(dir, DownloadRecords.FILE_NAME).isFile) return
        if (!File(base, DownloadRecords.FILE_NAME).isFile) return

        var moved = 0
        base.listFiles()?.filter { it.isFile }?.forEach { legacy ->
            // Hedef adı doluysa üzerine yazılmaz: iki defteri tek deftere ezmek,
            // kayıtların yarısını sessizce yok etmek olurdu.
            val target = File(dir, legacy.name)
            if (target.exists()) {
                log("devralma: ${LogRef.of(legacy.name)} hedefte var, yerinde bırakıldı")
                return@forEach
            }
            if (legacy.renameTo(target)) moved++ else log("devralma başarısız: ${LogRef.of(legacy.name)}")
        }

        // Yarım kalan `.part` dosyaları da sahipleriyle taşınır: yoksa "devam eden indirme"
        // ilk süpürmede sahipsiz kalıp silinirdi.
        val legacyTmp = File(base, StagingArea.TMP_DIR)
        val targetTmp = File(dir, StagingArea.TMP_DIR)
        legacyTmp.listFiles()?.forEach { legacy ->
            if (!targetTmp.isDirectory && !targetTmp.mkdirs()) {
                log("devralma: ${targetTmp.name} oluşturulamadı")
                return@forEach
            }
            val target = File(targetTmp, legacy.name)
            if (target.exists() || !legacy.renameTo(target)) {
                log("devralma: ${LogRef.of(legacy.name)} taşınamadı")
            }
        }
        legacyTmp.delete()

        if (moved > 0) log("devralma: $moved dosya ${dir.name} profiline taşındı")
    }
}
