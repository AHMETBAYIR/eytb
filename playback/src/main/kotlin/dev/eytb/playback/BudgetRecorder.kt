package dev.eytb.playback

import dev.eytb.policy.Minutes

/**
 * Milisaniye → **dakika** çevirisi; tek deftere (`:policy`/`BudgetLedger`) giden son adım.
 *
 * ## Neden böyle bir sınıf var
 *
 * `PolicyEngine.recordWatch(watched: Minutes)` dakika alır (`ticket-08` §9.1 bunu bir eksik
 * olarak işaretliyor, ama `:policy` bu ticket'ın sahipliği dışında). Naif çeviri — her flush'ı
 * ayrı ayrı kırpmak — iki yönde de yanlıştır:
 *
 * - 15 s'lik bir flush `Minutes(0)` olur: defter **hiç** dolmaz, bütçe bir bypass'a dönüşür.
 * - Yukarı yuvarlamak 40 dakikalık bütçeyi 59 s'lik tick'lerle tüketir.
 *
 * Doğru çeviri **birikimli** olanıdır: kırpıntı (`carry`) kaybolmaz, bir sonraki flush'a
 * eklenir. Böylece `deftere yazılan ms == taban(toplam izleme / 60 000)` olur ve hiçbir
 * dakika ne uydurulur ne affedilir.
 *
 * ## Ne kaybolur
 *
 * `carryMs` — henüz dakikaya tamamlanmamış izleme — belleğindedir. Süreç ölürse bu kuyruk
 * kaybolur: en fazla 59 999 ms. `WatchAccountant`'ın flush kuyruğu (≤15 s) ile birlikte
 * dürüst üst sınır budur; rapor bunu böyle söyler.
 */
class BudgetRecorder(private val record: (Minutes) -> Unit) {

    private var carryMs: Long = 0L
    private var recordedMinutes: Long = 0L

    /**
     * [watchedMillis] milisaniyelik izlemeyi deftere aktarır. Tam dakika oluşmadıysa
     * deftere **hiç** dokunmaz, süreyi birikimde tutar.
     */
    @Synchronized
    fun recordMillis(watchedMillis: Long) {
        if (watchedMillis <= 0L) return
        carryMs += watchedMillis

        val whole = carryMs / MS_PER_MINUTE
        if (whole <= 0L) return

        carryMs -= whole * MS_PER_MINUTE
        recordedMinutes += whole
        record(Minutes(whole))
    }

    /** Deftere yazılmış toplam (dakika). Teşhis ve testler için. */
    @Synchronized
    fun recordedMinutes(): Long = recordedMinutes

    /** Dakikaya tamamlanmayı bekleyen milisaniye. */
    @Synchronized
    fun pendingMillis(): Long = carryMs

    companion object {
        const val MS_PER_MINUTE: Long = 60_000L
    }
}
