package dev.eytb.download

/**
 * **Sınırlı** yeniden deneme kararı — saf, Android'siz, JVM'de test edilir.
 *
 * ## Neden (denetim `downloads.md` #1)
 *
 * Eskiden `RangeDownloader` bir `NETWORK`/`HTTP_TRANSIENT` hatasını `Stopped` olarak
 * döndürüyor, hat da onu doğrudan `FAILED` yazıyordu: 3 saniyelik bir kopma ya da tek bir
 * `503`, 200 MB indirilmiş bir işi kullanıcı müdahalesi olmadan "Hata" durumunda bırakıyordu.
 * Upstream aynı hatayı kendi içinde yutuyor: NewPipe `DownloadRunnable.java:118-150`
 * `maxRetry = 3`'e kadar **aynı blok** konumunu koruyarak, LibreTube
 * `DownloadService.kt:305-317` sayaç + kısa bekleme ile.
 *
 * ## Neden yalnız iki hata sınıfı
 *
 * Retry kararı **beyaz liste**: `NETWORK` ve `HTTP_TRANSIENT` dışındaki hiçbir sınıf
 * yeniden denenmez. Özellikle:
 *
 * - `CANCELLED` ve izin geri alma (`Stop.REVOKE`, `ContentDenied`/`CHANNEL_NOT_ALLOWED`)
 *   birer **karardır**, hata değil: yeniden denemek kapıyı atlamaya çalışmak olurdu
 *   (ADR-0001). Hattın durdurma kararı [Stop] ile geliyor ve retry döngüsü beklemeden
 *   önce onu soruyor.
 * - `NO_SPACE` yeniden denemekle düzelmez (yer açmak kullanıcının işi) ve `.part` artık
 *   silinmiyor (`DownloadFailure.keepsPartial`), yani yer açılınca "Yeniden dene" kaldığı
 *   yerden sürer.
 * - `HTTP_PERMANENT` (404/451), `CONTAINER` (inen bayt MP4 değil) ve `IO` kalıcıdır.
 *
 * ## Neden konum korunuyor
 *
 * Bizde devam konumu **dosya boyutunun kendisi** (`RangeDownloader` KDoc'u): aynı `.part`
 * ile yeniden çağırmak, upstream'in "blok konumunu koruyan" retry'ının birebir karşılığı.
 * Bu yüzden politika bir "yeniden başlat" değil, "aynı isteği tekrar dene" diyor.
 */
object DownloadRetryPolicy {

    /** Toplam deneme sayısı (ilk deneme dahil) — NewPipe `maxRetry = 3` ile aynı. */
    const val MAX_ATTEMPTS: Int = 3

    /**
     * Denemeler **arasındaki** bekleme: 1 sn, sonra 3 sn.
     *
     * Üstel değil ama artan: tek bir `503` genelde saniyeler içinde geçer, uzun bir bekleme
     * kullanıcıyı "takıldı" diye düşündürür. İptal bekleme sırasında da işler
     * ([DownloadPipeline] beklemeyi dilimleyip her dilimde `stop()` soruyor).
     */
    private val BACKOFF_MS: LongArray = longArrayOf(1_000L, 3_000L)

    sealed interface Decision {

        /** Aynı `.part` ile [afterMs] sonra yeniden dene. */
        data class Retry(val afterMs: Long) : Decision

        /** Vazgeç: hata kalıcı ya da deneme hakkı bitti. */
        data object GiveUp : Decision
    }

    /**
     * @param failure bu denemenin sonucu.
     * @param attempts **yapılmış** deneme sayısı (ilk deneme = 1).
     */
    fun decide(failure: DownloadFailure, attempts: Int): Decision {
        if (!isTransient(failure)) return Decision.GiveUp
        if (attempts >= MAX_ATTEMPTS) return Decision.GiveUp
        val index = (attempts - 1).coerceIn(0, BACKOFF_MS.lastIndex)
        return Decision.Retry(BACKOFF_MS[index])
    }

    /** Yeniden denenebilir tek sınıf ikilisi (beyaz liste — gerekçe sınıf KDoc'unda). */
    fun isTransient(failure: DownloadFailure): Boolean =
        failure == DownloadFailure.NETWORK || failure == DownloadFailure.HTTP_TRANSIENT
}
