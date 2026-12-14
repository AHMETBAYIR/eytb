package dev.eytb.index.room

/**
 * Çok adımlı depo işleminin **tek transaction** sözleşmesi.
 *
 * ## Neden tek bir sınıf
 *
 * `removeChannel` iki yazma yapıyor (videoları sil, kanalı tombstone'la), `store`/`upsert`
 * de kanal satırını okuyup videoları yazıyor, `load` iki okuma yapıyor (kanal satırı + satır
 * sayısı), `save` okuyup yazıyor. Bunların her biri ayrı ayrı `db.runInTransaction { }`
 * çağırdığında davranış doğruydu ama **sözleşme görünmüyordu**: yeni bir adım ekleyen
 * geliştirici onu sarmalayıcının içine koymayı unutabiliyor (bu tam olarak `load()`'da
 * olmuştu — iki sorgu arasında düşen bir yazma, tutarsız çift üretiyor).
 *
 * Burada sözleşme tek yerde: `atomic.run { … }` — blok ya bütünüyle görünür ya hiç.
 * Üretimde `runner` = `db.runInTransaction` (geri alma dahil); testte sahte bir çalıştırıcı
 * pencerenin **bir kez** açıldığını ve blok hata verirse **hiçbir adımın** kalmadığını
 * kanıtlıyor.
 *
 * Aynı başlangıç/bitiş sözleşmesi `:app`'te `SqliteBudgetJournal.read()` tarafından
 * `beginTransactionNonExclusive` + `endTransaction` ile uygulanır (bütçe okuması da iki
 * sorgudan oluşur ve tutarsız çift karar girdisi olamaz).
 */
class AtomicUnit(private val runner: (() -> Unit) -> Unit) {

    /** Kaç kez pencere açıldı — teşhis ve test sayacı. */
    var windows: Int = 0
        private set

    /**
     * Bloğu **tek pencerede** koşturur.
     *
     * @throws Throwable bloktan çıkan her şey aynen yukarı gider; `runner` geri almayı
     *   kendisi yapar (`runInTransaction` başarısız blokta `COMMIT` etmez).
     */
    fun <T> run(block: () -> T): T {
        var result: Result<T>? = null
        runner {
            windows++
            result = Result.success(block())
        }
        return result!!.getOrThrow()
    }
}
