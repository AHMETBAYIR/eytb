package dev.eytb

import kotlinx.coroutines.CancellationException

/**
 * [runCatching] yerine: **iptali yutmaz**.
 *
 * `CancellationException` da bir `Throwable`'dır, yani `runCatching` bir coroutine iptalini
 * sıradan bir hataya çevirir. Sıradan hatanın sonucu bellidir: blok `failure` döner, çağıran
 * `exceptionOrNull()` ile "iş yarıda kaldı" diye bir **hata mesajı** yazar, ve iptal edilmiş
 * bir coroutine'in strukturünü bozan şey de tam olarak budur (üst kapsam iptali beklerken alt
 * iş kendi hatasını raporlar).
 *
 * Kural, Flow'un ölçülmüş sırasıdır (`HomeFeedLoader.kt:418-422`): önce iptal → `throw`,
 * sonra gerçek hata → `Result.failure`. `Exception` yeterli: `Error` (OOM vb.) zaten
 * yakalanmamalı.
 *
 * Dönen değer `Result<T>`: çağrı yerleri `exceptionOrNull()`/`getOrNull()` desenini
 * değiştirmeden koruyor; değişen tek şey iptalin **artık** burada durmaması.
 */
internal inline fun <T> catchingCancellation(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
