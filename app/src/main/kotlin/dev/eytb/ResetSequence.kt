package dev.eytb

/**
 * **Sıfırlamanın sırası ve geç yazma kapısı** — saf Kotlin (Android tipi yok), JVM testinde
 * recording fake'lerle doğrulanır.
 *
 * ## Neden kapı
 *
 * Sıfırlama depoları sildikten sonra süreç hemen ölmüyor (makbuz 1,2 sn görünüyor; debug
 * köprüsünde 0,7 sn). Bu pencerede süpervizörün `flushNow()`'ı ya da oynatma servisinin
 * duruş yazması kapanmış `SQLiteOpenHelper`'ı yeniden açıp silinmiş dosyayı boş şemayla
 * geri yaratabilirdi. Kapı sıfırlamanın **başında** kapanır; kapalıyken [guard] bloğu hiç
 * koşturmaz. Kapanış süren bir yazmayı bekler: `close()` döndüğünde artık uçuşta yazma yok.
 */
internal class ResetGate {

    private val lock = Any()
    private var closed = false

    fun close() {
        synchronized(lock) { closed = true }
    }

    val isClosed: Boolean
        get() = synchronized(lock) { closed }

    /** Kapı açıksa [block]'u koşturur; kapalıysa dokunmadan `null` döner. */
    fun <T> guard(block: () -> T): T? =
        synchronized(lock) {
            if (closed) null else block()
        }

    companion object {
        /** Süreç ömrülük kapı — [ResetHolder] kapatır; testler kendi örneğini kurar. */
        val process = ResetGate()
    }
}

/**
 * **Önce** kapı kapanır ve yazarlar durur, **sonra** depolar [ResetRunner] sırasıyla
 * silinir. Ters sıra (ya da durdurmanın geri dönmemesi) geç yazmanın silinmiş dosyayı
 * geri yaratmasına izin verirdi.
 *
 * `stopWriters` içindeki her adım kendi hatasını yutar ([ResetHolder] `runCatching`):
 * bir yazarı durdurmak düşse bile kalan depolar silinmeye devam eder.
 */
internal class ResetSequence(
    private val gate: ResetGate,
    private val stopWriters: () -> Unit,
    private val wipe: (ResetStore) -> Boolean,
) {

    fun run(): List<ResetOutcome> {
        gate.close()
        stopWriters()
        return ResetRunner.run(wipe)
    }
}
