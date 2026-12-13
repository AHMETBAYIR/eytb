package dev.eytb.playback

import androidx.media3.common.Player

/**
 * Bir "kaldığı yer" yazımının **kararı**.
 *
 * Karar ile uygulama ayrıldı çünkü üç bulgu (denetim `player-core.md` #6, `library.md` #3,
 * `lifecycle.md` #2) aynı sözleşmenin üç yüzüydü: *hangi değer ne zaman yazılır*.
 * `PlaybackService` bir `MediaSessionService`; JVM'de kurulamıyor, yani bu kural orada
 * kalsaydı test edilemezdi.
 */
sealed interface ResumeWrite {

    /** **Hiç yazma.** Satırdaki konum ve süre olduğu gibi kalır. */
    data object Skip : ResumeWrite

    /** Olağan ilerleme. [positionMs] süreyi aşmaz (kırpılmış). */
    data class Position(val positionMs: Long) : ResumeWrite

    /**
     * Sonun toleransı içinde: satır **bitmiş** olarak yazılır (`positionMs = durationMs`).
     *
     * "Bitmiş" modelimizde ayrı bir bayrak değil, konumun süreye eşit olması
     * ([WatchRow.isFinished]); bitmiş satır [WatchStore.positionOf] tarafından 0 döner, yani
     * video baştan başlar.
     */
    data class Finished(val durationMs: Long) : ResumeWrite
}

/**
 * "Kaldığı yer" sözleşmesi — **yazma** ve **okuma** kararı. Saf, Android'siz, JVM'de test
 * edilir (media3'ün `STATE_*` / `TIME_UNSET` sabitleri derleme zamanı sabiti: çalışma
 * zamanında Android sınıfı yüklenmiyor).
 *
 * ## Neden iki taraf birden
 *
 * Aynı satır iki farklı yoldan okunuyor: yazma (`recordResume`, 10 sn'de bir) ve okuma
 * (`positionOf` → hazırlama başlangıcı). Kuralları iki yere dağıtmak, "yazdığımı okumuyorum"
 * sınıfı hatalar üretiyordu:
 *
 * - **yazma** 0'ı kaydedebiliyordu (`stop()` sonrası, IDLE, canlı yayında süre 0) → satır
 *   şeritten düşüyordu; upstream (LibreTube `PlayerHelper.kt:834-837`) bunu hiç yazmıyor.
 * - **okuma** sonun toleransını bilmiyordu: bitmeye 2 sn kala kapatılan video yeniden
 *   açıldığında 2 sn oynayıp bitiyordu (Flow `PlaybackResumePolicy.kt:6-27`).
 *
 * ## Sabitler nereden
 *
 * `1_500 ms` / `%98` / `500 ms` / `4 saat`: Flow'un `PlaybackResumePolicy`'si (GPL-3.0,
 * `docs/ATTRIBUTION.md`). Değerler upstream'de ölçülmüş; uydurulmadı.
 */
object PlaybackResumePolicy {

    /** Bu kadar süre kaldıysa video **bitmiştir** (Flow: `1_500L`). */
    const val END_TOLERANCE_MS: Long = 1_500L

    /** ...veya sürenin bu yüzdesine ulaştıysa (Flow: `%98`) — uzun videoda 1.5 sn çok küçük. */
    const val END_PERCENT: Long = 98L

    /** Bunun altındaki konum "başlamamış" sayılır: baştan açmak daha doğru (Flow: `500L`). */
    const val MIN_RESUME_MS: Long = 500L

    /** Süresi bilinmeyen satırda bundan ileri bir konum artık güvenilmez (Flow: 4 saat). */
    const val MAX_UNKNOWN_DURATION_RESUME_MS: Long = 4L * 60L * 60L * 1000L

    /**
     * **Yazma** kararı.
     *
     * | Girdi | Karar | Neden |
     * |---|---|---|
     * | `playbackState` IDLE | [ResumeWrite.Skip] | Oynatıcı boş: `currentPosition` 0'dır, yazmak satırı siler |
     * | `playbackState` ENDED | [ResumeWrite.Skip] | Bitiren satırı `markFinished` yazar; son kareyi konum yazmak videoyu anında bitirir |
     * | konum ≤ 0 | [ResumeWrite.Skip] | Aynı sebep: 0 "bilinmiyor"dur, "başlangıç" değil |
     * | süre bilinmiyor (> 0 değil) | [ResumeWrite.Position] | Konum yazılır; **süre** yazılmaz, depo sakladığını korur |
     * | sonun toleransı içinde | [ResumeWrite.Finished] | "2 saniye kala bıraktı" → bitmiş sayılır |
     * | diğer | [ResumeWrite.Position] | Olağan ilerleme, süreye kırpılır |
     *
     * @param playbackState `Player.STATE_*` (media3 sabiti doğrudan geçirilir, eşleme yok).
     */
    fun write(
        positionMs: Long,
        durationMs: Long,
        playbackState: Int,
    ): ResumeWrite {
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
            return ResumeWrite.Skip
        }
        // `C.TIME_UNSET` negatiftir, yani bu kontrol onu da kapsar.
        if (positionMs <= 0L) return ResumeWrite.Skip
        if (durationMs <= 0L) return ResumeWrite.Position(positionMs)
        if (isNearEnd(positionMs, durationMs)) return ResumeWrite.Finished(durationMs)
        return ResumeWrite.Position(positionMs.coerceAtMost(durationMs))
    }

    /**
     * Videonun **başlangıç** konumu — yazma politikasının okuma tarafı.
     *
     * - konum ≤ [MIN_RESUME_MS] → `0` (bir saniyelik bakış "kaldığı yer" değil),
     * - süre bilinmiyor: [MAX_UNKNOWN_DURATION_RESUME_MS] üzeri → `0`, altı olduğu gibi,
     * - sonun toleransı içinde → `0` (eski satırlar bu toleranstan önce yazıldı),
     * - diğer → konum, süreye kırpılmış.
     */
    fun resumeStart(positionMs: Long, durationMs: Long): Long {
        if (positionMs <= MIN_RESUME_MS) return 0L
        if (durationMs <= 0L) {
            return if (positionMs > MAX_UNKNOWN_DURATION_RESUME_MS) 0L else positionMs
        }
        if (isNearEnd(positionMs, durationMs)) return 0L
        return positionMs.coerceAtMost(durationMs)
    }

    /**
     * Bitişe "yetti mi"? Kalan ≤ [END_TOLERANCE_MS] **veya** konum ≥ `%98`.
     *
     * Yüzde hesabı tamsayıyla: `durationMs * 0.98f` uzun videoda (4 saat ≈ 1.4e7 ms) float
     * mantisasında yuvarlanır; `positionMs * 100 >= durationMs * 98` yuvarlamıyor.
     */
    fun isNearEnd(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs <= 0L || durationMs <= 0L) return false
        if (durationMs - positionMs <= END_TOLERANCE_MS) return true
        return positionMs * 100L >= durationMs * END_PERCENT
    }
}
