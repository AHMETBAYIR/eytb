package dev.eytb.gate

/**
 * **Sessiz reklam detektörü** — süre iddiası (ticket 25).
 *
 * ## Neden süre
 *
 * Reklam bizim yolumuzda **oynatıcıya** enjekte edilemez (oynatıcı YouTube'un değil, bizim
 * MPD'miz, bkz. AGENTS.md). Akışa karışabilmesinin tek yolu sunucunun reklamı **akışın
 * kendisine** dikmesidir — ve o zaman tek gözlemlenebilir iz şudur: **süre uzar.** 10
 * dakikalık bir video 10:30 sürer, 30 saniyelik bir video 19 saniyelik içerik + 15 saniyelik
 * pre-roll olur. Bu yüzden "kaynağın bildirdiği süre" ile "elimizdeki akışın süresi" aynı
 * olmak zorunda; fark bir reklam iddiasıdır.
 *
 * Aynı iddia iki yolda da geçerli ve tek yerde yazılı:
 *
 * - **Oynatma** (`:canary`): seçilen ses/video akışının süresi videonun süresine eşit.
 * - **İndirme** (`:download`): indirilen parçanın süresi kaynak akışın süresine eşit.
 *   ADR-0010'dan sonra indirme bir **iz demeti** (mux yok), yani iddia değişmiyor: her izin
 *   süresi kaynağınkiyle aynı olmalı. Yarım/kesik bir indirme **kısa** çıkar; reklam **uzun**.
 *   Bağlanma noktası `:download`'dadır (bu modül Android'siz kaldığı için yardımcı burada);
 *   `:download` bu nesneyi çağırdığı an aynı karar orada da geçerli olur.
 *
 * ## Tolerans neden var, neden bu kadar
 *
 * İki taraf da milisaniye hassasiyetinde değil: `VideoStreams.durationSeconds` tam saniyeye
 * **kırpılıyor** (yani tek başına 1000 ms'ye kadar sapma normal) ve extractor'ın
 * `approxDurationMs`'i yuvarlanmış bir toplamdan geliyor. Bu yüzden [TOLERANCE_MS] 2 saniye:
 * gerçek bir reklamın en kısa hâli bile (bumper 6 s, pre-roll 15 s) bunun çok üstünde, ve
 * toleransı büyütmek reklamı **saklar**. Daraltmak ise gerçek bir saniye kırpmasını kırmızıya
 * çevirirdi — uydurma alarm.
 */
object StreamDurations {

    /** İki süre arasında "aynı" sayılan fark. Gerekçesi sınıf KDoc'unda. */
    const val TOLERANCE_MS: Long = 2_000

    /**
     * Karşılaştırmanın sonucu.
     *
     * [LONGER] reklam şüphesidir — bu nesnenin varlık sebebi. [SHORTER] reklam değil ama
     * başka bir sessiz bozulmadır (kesik indirme, yarım segment). [UNKNOWN] iddia
     * kurulamadı: iki taraftan biri süresini bilmiyor. **Uydurma kırmızı yok** — ama
     * canary bunu `unknown` diye **raporlar**, sessizce yutulmaz.
     */
    enum class Verdict { MATCH, LONGER, SHORTER, UNKNOWN }

    /** [actualMs] referansa göre nerede? Bkz. [Verdict]. */
    fun verdict(referenceMs: Long?, actualMs: Long?, toleranceMs: Long = TOLERANCE_MS): Verdict {
        if (referenceMs == null || actualMs == null) return Verdict.UNKNOWN
        if (referenceMs <= 0 || actualMs <= 0) return Verdict.UNKNOWN
        return when {
            actualMs > referenceMs + toleranceMs -> Verdict.LONGER
            actualMs < referenceMs - toleranceMs -> Verdict.SHORTER
            else -> Verdict.MATCH
        }
    }

    /**
     * İddianın tutmadığı her durum için **tek** cümle; tutuyorsa boş liste.
     *
     * Liste döndürmek bilinçli: çağıran hem `check(problems.isEmpty())` diyebilir hem de
     * rapora koyabilir. Fırlatan bir API, canary'nin rapor satırını üretmesini zorlaştırırdı.
     */
    fun problems(
        label: String,
        referenceMs: Long?,
        actualMs: Long?,
        toleranceMs: Long = TOLERANCE_MS,
    ): List<String> = when (verdict(referenceMs, actualMs, toleranceMs)) {
        Verdict.MATCH, Verdict.UNKNOWN -> emptyList()
        Verdict.LONGER -> listOf(
            "$label: akış ${actualMs}ms, kaynak ${referenceMs}ms — " +
                "${(actualMs!! - referenceMs!!) / 1000}s daha **uzun** (reklam eklenmiş olabilir)",
        )
        Verdict.SHORTER -> listOf(
            "$label: akış ${actualMs}ms, kaynak ${referenceMs}ms — " +
                "${(referenceMs!! - actualMs!!) / 1000}s daha **kısa** (kesik/yarım akış)",
        )
    }

    /** Kırmızıysa fırlatır. Canary ve indirme hattı için tek satırlık kullanım. */
    fun requireMatch(
        label: String,
        referenceMs: Long?,
        actualMs: Long?,
        toleranceMs: Long = TOLERANCE_MS,
    ) {
        val found = problems(label, referenceMs, actualMs, toleranceMs)
        check(found.isEmpty()) { found.joinToString(" | ") }
    }

    /** İnsan-okur kanıt: `audio=596000ms/match`. */
    fun describe(label: String, referenceMs: Long?, actualMs: Long?): String {
        val verdict = verdict(referenceMs, actualMs)
        val shown = if (actualMs == null) "unknown" else "${actualMs}ms"
        return "$label=$shown/${verdict.name.lowercase()}"
    }
}
