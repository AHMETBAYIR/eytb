package dev.eytb.download

/**
 * Yer ayı hesabı — saf aritmetik, `StatFs` yok (o `:app`/servis tarafında ölçülüp enjekte edilir).
 *
 * ## Neden **toplam**, neden 2× değil
 *
 * Eski hat 2× istiyordu çünkü mux ham çift ile çıktıyı aynı anda diskte tutuyordu. ADR-0010
 * mux'u kaldırdı: izler son adlarına **rename** ile taşınıyor, ikinci kopya hiç doğmuyor.
 * Yani gereken yer **izlerin toplamı** kadardır ([required]); 2× istemek, sığan bir indirmeyi
 * gereksiz yere reddetmek olurdu (300 MB'lık bir video için 300 MB fazla).
 *
 * ## Neden alt sınır
 *
 * 32 MB: Android'in "disk neredeyse dolu" davranışı (yazma hataları, sistem günlüğü) ve
 * parça hâlinde (DVR) indirmenin ara ihtiyaçları için pay. Araştırma §4.2: 5 GB üst sınır +
 * 1 GB pay öneriyor; buradaki sabit tek bir indirmenin *başlaması* için gereken en az alan.
 */
object DownloadBudget {

    /** Tek indirme için gereken en az boş alan (bayt). */
    const val MIN_FREE_BYTES: Long = 32L * 1024 * 1024

    /**
     * İzlerin **toplamı** bilindiğinde gereken boş alan.
     *
     * Bilinmiyorsa (henüz `Content-Range` gelmedi) `null` → "karar verilemiyor" ve
     * çağıran **başlatmaz** (fail-closed).
     */
    fun required(videoBytes: Long, audioBytes: Long): Long? {
        if (videoBytes <= 0 || audioBytes < 0) return null
        return videoBytes + audioBytes
    }

    /** İz demetinin toplamı — N izli modelin tek hesabı. */
    fun total(trackBytes: List<Long>): Long? {
        if (trackBytes.isEmpty()) return null
        if (trackBytes.any { it < 0 }) return null
        val sum = trackBytes.sum()
        return if (sum <= 0L) null else sum
    }

    /**
     * İndirme başlamadan önce sorulan soru.
     *
     * `required = null` → hayır (ölçülemiyorsa başlatma). Aksi hâlde indirilecek baytlar
     * **ve** rezerv ([MIN_FREE_BYTES]) sığmalı: indirici her parçadan önce aynı rezervi
     * soruyor, yani `free >= required` yetmez — son parçada "yer yok" düşerdi.
     */
    fun fits(freeBytes: Long, required: Long?): Boolean {
        if (required == null) return false
        return freeBytes >= required + MIN_FREE_BYTES
    }
}
