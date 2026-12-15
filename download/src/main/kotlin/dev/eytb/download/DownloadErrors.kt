package dev.eytb.download

/**
 * Yerel yazma hatasının **errno**'dan sınıflanması.
 *
 * ## Neden mesaj eşlemesi, `ErrnoException` değil
 *
 * `android.system.ErrnoException` yalnız Android'de var; `:download` hattı JVM'de
 * (emülatörsüz) test ediliyor. Ama hatanın kararı Android'e bağlı olamaz: "yer yok" ile
 * "izin yok" arasındaki fark, kullanıcıya ne söyleneceğini ve `.part` dosyasının
 * saklanıp saklanmayacağını belirliyor (`DownloadFailure.keepsPartial`). Bu yüzden sınıflama
 * **taşınabilir**: `ErrnoException`in `errno` sayısı (`28`, `122`, `13`) ve platformun
 * İngilizce mesajı (`No space left on device`) aynı tabloda okunur.
 *
 * Eşleme eskiden `freeBytes() < reserveBytes` tahminine dayanıyordu: yazma hatası geldiğinde
 * "yer kalmamış olmalı" diye **tahmin** ediliyordu. Yer varken bir yazma hatası (kota, izin)
 * "yer yok" diye raporlanıyor ve `.part` boşuna saklanıyordu; tersi de oluyordu — disk
 * dolduğunda `errno 28` "IO" sayılıp yarım dosya **siliniyordu**. Buradaki tablo hatanın
 * kendi kanıtını kullanır.
 */
object DownloadErrors {

    /** Eşlemenin sonucu: hata sınıfı + kullanıcıya gösterilecek **Türkçe** gerekçe. */
    data class Mapped(val failure: DownloadFailure, val detail: String)

    /**
     * Yazma/okuma sırasında düşen bir hatayı sınıflar.
     *
     * @param e yakalanan istisna (`ErrnoException`, `IOException`, …).
     */
    fun fromWrite(e: Throwable): Mapped = classify(e.message)

    /** İstisna tanımı — kullanıcıya/kayıta giden tek biçim: `Sınıf: mesaj` (adres ayıklanır). */
    fun describe(e: Throwable): String = "${e.javaClass.simpleName}: ${redact(e.message)}"

    fun classify(message: String?): Mapped {
        val text = redact(message)
        val upper = text.uppercase()

        return when {
            isNoSpace(upper) -> Mapped(DownloadFailure.NO_SPACE, "yer yok: $text")
            isPermission(upper) -> Mapped(DownloadFailure.IO, "izin yok (EACCES): $text")
            isReadOnly(upper) -> Mapped(DownloadFailure.IO, "salt okunur dosya sistemi (EROFS): $text")
            else -> Mapped(DownloadFailure.IO, text.ifEmpty { "yerel yazma hatası" })
        }
    }

    /**
     * İmzalı adres mesajdan çıkarılır. Android'in `HttpURLConnection.getInputStream()`'ı 4xx'te
     * `FileNotFoundException(url)` fırlatır ve URL `sig=`/`expire=` taşır; bu metin kayıt
     * satırına, bildirime ve logcat'e gidiyor. Adres **hiçbir yola** giremez.
     */
    fun redact(message: String?): String {
        val text = message.orEmpty()
        return ADDRESS.replace(text, "<adres>")
    }

    private val ADDRESS = Regex("""(https?://|videoplayback\?)[^\s""'<>]*""", RegexOption.IGNORE_CASE)

    private fun isNoSpace(upper: String): Boolean =
        upper.contains("ENOSPC") ||
            upper.contains("EDQUOT") ||
            upper.contains("NO SPACE LEFT") ||
            upper.contains("NO SPACE") ||
            upper.contains("DISK FULL") ||
            errno(upper) == 28 || // ENOSPC
            errno(upper) == 122 // EDQUOT

    private fun isPermission(upper: String): Boolean =
        upper.contains("EACCES") ||
            upper.contains("EPERM") ||
            upper.contains("PERMISSION DENIED") ||
            errno(upper) == 13 || // EACCES
            errno(upper) == 1 // EPERM

    private fun isReadOnly(upper: String): Boolean =
        upper.contains("EROFS") ||
            upper.contains("READ-ONLY FILE SYSTEM") ||
            errno(upper) == 30 // EROFS

    /** `errno 28`, `errno=28`, `errno: 28` → 28. Bulunamazsa `-1`. */
    private fun errno(upper: String): Int =
        ERRNO.find(upper)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1

    private val ERRNO = Regex("""ERRNO\s*[:=]?\s*(\d+)""")
}
