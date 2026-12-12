package dev.eytb.index

import java.text.Normalizer
import java.util.Locale

/**
 * Arama için metin katlama.
 *
 * Neden var: SQLite'ın `unicode61` tokenizer'ı `ş/ğ/ü/ö/ç` ve `İ` aksanlarını kendisi
 * atar **ama `ı ↔ i` eşlemesini yapmaz**. Sonuç: `Kılıç` indekste `kılıc` olarak durur,
 * çocuk `kilic` yazdığında hiçbir şey bulamaz. Bu, Türkçe için sessiz ve sinir bozucu
 * bir arama hatasıdır.
 *
 * Kural: **yazma yolunda da sorgu yolunda da aynı fonksiyon** kullanılır. Çıktı yalnızca
 * `[a-z0-9 ]` içerir; bu, FTS operatörlerinin (`*`, `"`, `(`, `NEAR`, `-`) metinden
 * sızmasını yapısal olarak imkânsız kılar.
 *
 * Kanıt: `docs/research/ticket-06-local-index.md` §2.
 */
object TurkishFold {

    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val WHITESPACE = Regex("\\s+")

    /**
     * Ek karakter eşlemeleri.
     *
     * NFD ayrıştırması `ş`→`s`+cedilla, `ü`→`u`+diaeresis çözer ve işaretler atılır.
     * `ı` (noktasız i) ayrışmaz, `â/î/û` ise düzleşmez — bunlar burada elle eşlenir.
     */
    private val EXTRA_FOLDS: Map<Char, Char> = mapOf(
        'ı' to 'i',
        'â' to 'a',
        'î' to 'i',
        'û' to 'u',
    )

    fun fold(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val withoutMarks = COMBINING_MARKS.replace(decomposed, "")
        val lowered = withoutMarks.lowercase(Locale.ROOT)

        val mapped = StringBuilder(lowered.length)
        for (ch in lowered) {
            when {
                ch in 'a'..'z' -> mapped.append(ch)
                ch in '0'..'9' -> mapped.append(ch)
                ch in EXTRA_FOLDS -> mapped.append(EXTRA_FOLDS.getValue(ch))
                else -> mapped.append(' ')
            }
        }

        return WHITESPACE.replace(mapped, " ").trim()
    }

    /**
     * Kullanıcının yazdığı sorguyu FTS ifadesine çevirir.
     *
     * Katlar, `[a-z0-9]` parçalara böler, 2 karakterden kısa parçaları atar, her parçayı
     * önek aramasına (`tok*`) çevirir ve **boşlukla** birleştirir. Boş sorgu
     * **çalıştırılmaz** — boş `MATCH` SQLite'ta hata verir.
     *
     * **`AND` KULLANILMAZ.** Android'in platform FTS4'ü standart sorgu sözdizimiyle
     * derlenmiş (`SQLITE_ENABLE_FTS3_PARENTHESIS` yok): `AND` bir operatör değil, aranan
     * düz bir kelimedir. Cihazda ölçüldü (2026-12-12):
     *
     * ```
     * MATCH 'kilic* AND baligi*'  →  0 sonuç
     * MATCH 'kilic* baligi*'      →  1 sonuç   (boşluk = örtük AND)
     * ```
     *
     * Yani `AND` ile birleştirmek çok kelimeli aramayı sessizce boşa çıkarır.
     */
    fun toMatchQuery(raw: String): String? {
        val tokens = fold(raw)
            .split(' ')
            .filter { it.length >= 2 }

        if (tokens.isEmpty()) return null

        return tokens.joinToString(" ") { "$it*" }
    }
}
