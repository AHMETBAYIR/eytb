package dev.eytb.download

/**
 * Yer ayı hesabı — saf aritmetik, `StatFs` yok (o `:app`/servis tarafında ölçülüp enjekte edilir).
 *
 * ## Neden 2×
 *
 * Mux, ham çift ile çıktıyı **aynı anda** diskte tutar (araştırma §1.2/§4.2): indirme
 * bittiğinde `<id>.mp4.part` yazılırken `.v.part` + `.a.part` hâlâ duruyor. Yani 300 MB'lık
 * bir video için tepe tüketim ~600 MB. Bunu hesaba katmayan bir "yer var mı" kontrolü,
 * dolduğu anda yarıda kalan ve **silinemeyen** (çünkü önce yer açmak gerekir) bir indirme
 * üretir.
 *
 * ## Neden alt sınır
 *
 * 32 MB: mux'un kendi geçici ihtiyaçları ve Android'in "disk neredeyse dolu" davranışı
 * (yazma hataları, sistem günlüğü) için pay. Araştırma §4.2: 5 GB üst sınır + 1 GB pay
 * öneriyor; buradaki sabit tek bir indirmenin *başlaması* için gereken en az alan.
 */
object DownloadBudget {

    /** Tek indirme için gereken en az boş alan (bayt). */
    const val MIN_FREE_BYTES: Long = 32L * 1024 * 1024

    /** Mux tepe tüketimi: ham çift + çıktı + biraz pay. */
    const val PEAK_FACTOR: Long = 2

    /**
     * `videoBytes + audioBytes` bilindiğinde gereken boş alan.
     *
     * Bilinmiyorsa (henüz `Content-Range` gelmedi) `null` → "karar verilemiyor" ve
     * çağıran **başlatmaz** (fail-closed).
     */
    fun required(videoBytes: Long, audioBytes: Long): Long? {
        if (videoBytes <= 0 || audioBytes < 0) return null
        return (videoBytes + audioBytes) * PEAK_FACTOR
    }

    /**
     * İndirme başlamadan önce sorulan soru.
     *
     * `required = null` → hayır (ölçülemiyorsa başlatma). Aksi hâlde hem tepe tüketim hem
     * alt sınır karşılanmalı.
     */
    fun fits(freeBytes: Long, required: Long?): Boolean {
        if (required == null) return false
        return freeBytes >= maxOf(required, MIN_FREE_BYTES)
    }
}
