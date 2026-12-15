package dev.eytb.download

/**
 * Bir parçanın toplam boyutu — **ilk bayttan önce** sorulan sorunun cevabı.
 *
 * `RangeDownloader.probeTotal` üretiyor: tek bir `bytes=0-0` isteği (gövde 1 bayt) ve
 * `Content-Range: bytes 0-0/N` başlığı. Üç hâl, üç ayrı sonuç: boyut biliniyor, sunucu
 * boyut **bildirmedi**, ya da istek **düştü** (sınıfı belli bir hata ile).
 *
 * Ayrım önemli: "404 aldım" ile "boyut vermedi" aynı kullanıcı mesajını hak etmiyor
 * (denetim `downloads.md` #9'un ruhu: hata sınıfı tahminle değil, gelen yanıttan).
 */
sealed interface TrackProbe {

    data class Known(val total: Long) : TrackProbe

    /**
     * **Tahmini** toplam — DVR kaydında (ticket 43) toplam boyut sunucuda yok: parçaların
     * her biri kendi kaynağı. `bitrate × süre` ile tahmin ediliyor ([SegmentPlan.estimatedBytes]).
     * Ön kontrol bu sayıyı **kullanır** (sessizce atlamaz), ama ölçüm olarak sunmaz:
     * tahminin altında kalınan bir durumda indirici parça başına boş alan kontrolünde
     * durur ve yarım dosya korunur.
     */
    data class Estimated(val total: Long) : TrackProbe

    /** Sunucu yanıt verdi ama boyutu söylemedi (ör. `200` + `Content-Length` yok). */
    data object Unknown : TrackProbe

    /** İstek düştü: ağ, `5xx/429`, ya da kalıcı bir ret. */
    data class Failed(val failure: DownloadFailure, val detail: String) : TrackProbe

    /** Ön kontrolün kullanacağı toplam; `null` = ölçülemedi/tahmin edilemedi. */
    val bytesOrNull: Long?
        get() = when (this) {
            is Known -> total
            is Estimated -> total
            is Unknown, is Failed -> null
        }
}

/**
 * İndirme **başlamadan** verilen tek karar: "bu iş bu cihaza sığar mı?"
 *
 * ## Neden gerekli (denetim `downloads.md` #2)
 *
 * Kontrol eskiden `DownloadPipeline`ın **sonunda**, iki iz de indikten sonra yapılıyordu:
 * 300 MB indirilip sonra "yer yok" deniyor, üstelik `NO_SPACE` yarım dosyayı siliyordu.
 * Harcanan bant genişliği ve indirilen baytlar tamamen çöpe gidiyordu. Upstream
 * (NewPipe `DownloadDialog.java:845-852`) seçilen akışın boyutunu **başlamadan** boş alanla
 * karşılaştırıp hiç başlatmıyor.
 *
 * ## Neden ayrı sınıf
 *
 * Karar saf aritmetik + metin: `StatFs` yok, ağ yok, dosya sistemi yok. Çağıran boyutları
 * (ölçülmüş [TrackProbe]) ve boş alanı **veriyor**. Yani "yer yok" reddi emülatörsüz, tek
 * satırlık bir testle kanıtlanabiliyor.
 *
 * ## Neden **toplam**
 *
 * ADR-0010: indirme bir iz demetidir. Ön kontrol izlerin **toplamını** kullanır (mux payı
 * yok — mux kaldırıldı). Kural aynı kalıyor: karar **ilk bayttan önce** verilir, çünkü
 * sığmayan bir indirmeyi başlatıp yarıda durdurmak, diskte yeri olmayan bir dosya bırakır.
 *
 * ## Neden fail-closed
 *
 * Boyut bilinmiyorsa `Proceed` **denmez** (`DownloadBudget.required` `null` → "ölçemiyorsan
 * başlatma"). Sunucunun boyut vermemesi geçici bir durum olabilir: satır `FAILED` olur,
 * kullanıcı "Yeniden dene"ye basar ve ölçüm o zaman tutabilir. Sığmayan bir indirmeyi
 * başlatıp 300 MB sonra durdurmak, ölçemediğimizde hiç başlamamaktan kesin olarak kötü.
 */
object DownloadPreflight {

    /** Karar. [Refused.error] **kullanıcıya gösterilen** cümledir (kayda yazılır). */
    sealed interface Verdict {

        /** Yer var: ilk bayt istenebilir. */
        data object Proceed : Verdict

        /** Başlamadan reddedildi: `FAILED` satırı + [error]. */
        data class Refused(val error: String) : Verdict
    }

    /**
     * @param video video parçasının ölçümü.
     * @param audio ses parçasının ölçümü.
     * @param freeBytes cihazda kalan boş alan (`StatFs`), indirme kökü için.
     * @param usedBytes kütüphanede **diskte** duran indirme boyutu (`LocalLibrary.usedBytes`).
     * @param maxBytes uygulama geneli üst sınır.
     */
    fun decide(
        video: TrackProbe,
        audio: TrackProbe,
        freeBytes: Long,
        usedBytes: Long,
        maxBytes: Long,
        /**
         * `true` = **yalnız ses** iniyor (ticket 33, ADR-0010 tek izli demet): [video]
         * **sayılmaz** ve hiç ölçülmemiş olması (`Unknown`) ret sebebi değildir.
         *
         * Bayrak, `null` geçirmek yerine bilinçli: `null` "ölçülemedi" demek olurdu ve bu
         * sınıfın fail-closed kuralı onu **reddeder** — iki durumu tek değerde birleştirmek
         * "yer yok" ile "yalnız ses"i karıştırırdı.
         */
        audioOnly: Boolean = false,
        /** `true` = tek dosyalık (muxed) yedek iniyor (ADR-0028): yalnız [video] sayılır. */
        singleOnly: Boolean = false,
    ): Verdict {
        val probes = when {
            audioOnly -> listOf(audio)
            singleOnly -> listOf(video)
            else -> listOf(video, audio)
        }

        // Ölçüm düştüyse: sınıfı söyle (kalıcı ret ile ağ kopması aynı cümleyi hak etmiyor).
        probes.filterIsInstance<TrackProbe.Failed>().firstOrNull()?.let {
            return Verdict.Refused("${it.failure}: ${it.detail}")
        }

        val sizes = probes.map { it.bytesOrNull }
        if (sizes.any { it == null }) {
            return Verdict.Refused("indirme boyutu öğrenilemedi (sunucu boyut bildirmedi) — tekrar dene")
        }

        // ADR-0010: gereken yer = izlerin **toplamı** (mux ikinci kopyası yok).
        val required = DownloadBudget.total(sizes.filterNotNull())
            ?: return Verdict.Refused(
                "indirme boyutu geçersiz (${sizes.filterNotNull().joinToString { formatBytes(it) }}) — tekrar dene",
            )

        // Üst sınır: **sessizce bir şey silinmez** (ADR-0006). Yalnız söylenir.
        if (usedBytes + required > maxBytes) {
            return Verdict.Refused(
                "yer yok: gereken ~${formatBytes(required)}, " +
                    "kullanılan ${formatBytes(usedBytes)} / sınır ${formatBytes(maxBytes)} — " +
                    "önce bir indirme sil",
            )
        }

        // Boş alan: izlerin toplamı **artı** dokunulmayacak rezerv. İndirici her parçadan önce
        // aynı rezervi soruyor (`RangeDownloader.reserveBytes`); eskiden `max(required, 32 MB)`
        // diyorduk ve 32 MB eşiğinde başlayan küçük bir indirme son parçada "yer yok" diye
        // düşüyordu. İki kural artık aynı sayıyı söylüyor ([DownloadBudget.fits]).
        if (!DownloadBudget.fits(freeBytes, required)) {
            return Verdict.Refused(
                "yer yok: gereken ~${formatBytes(required)} + ${formatBytes(DownloadBudget.MIN_FREE_BYTES)} pay, " +
                    "boş ${formatBytes(freeBytes)} — yer açıp tekrar dene",
            )
        }

        return Verdict.Proceed
    }

    /**
     * Bayt → okunur boyut, Türkçe ondalık **virgül** (`612,4 MB`).
     *
     * `:app`'teki `DownloadRowText.formatBytes` ile aynı dil; bilinçli olarak kopyalanmış
     * küçük bir fonksiyon: `:download` `:app`'e bağımlı olamaz (modül yönü tek).
     */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "${oneDecimal(kb)} kB"
        val mb = kb / 1024.0
        if (mb < 1024.0) return "${oneDecimal(mb)} MB"
        return "${oneDecimal(mb / 1024.0)} GB"
    }

    private fun oneDecimal(value: Double): String {
        val rounded = kotlin.math.round(value * 10).toLong()
        val whole = rounded / 10
        val rest = rounded % 10
        return if (rest == 0L) "$whole" else "$whole,$rest"
    }
}
