/*
 * Kaynak: eytb (yeni dosya). Karar tablosu `docs/briefs/21.md` §4'ten birebir alındı;
 * Flow'un `QueuePageSource`'u **kopyalanmadı** — o, listeyi `MediaItem`'a çevirip kapıyı
 * atlıyor (ADR-0001; ADR-0005 "kapıyı atlayan doğrudan oynatma yolları — kopyalanmaz").
 */
package dev.eytb.playback

import dev.eytb.policy.DenyReason

/**
 * Kuyruk imleci + **karar tablosu** — saf, Android'siz.
 *
 * ## Neden burada, `:app`'te değil
 *
 * Kapının sorulduğu tek yer `ContentSource.streams()` ve o serviste çağrılıyor. Atlamayı
 * fiilen uygulayan da servis olmalı: `:app` her öğeyi önceden çözerse maliyet ikiye katlanır
 * (ölçüm: 1.6–1.9 s / 6 HTTP çağrısı) ve **ikinci bir karar noktası** doğar. Bu sınıf o
 * kararı *vermez*; yalnız "kapı şunu dedi, kuyrukta ne olur" sorusunu cevaplar.
 *
 * ## Kuyruk ne taşır
 *
 * Yalnız **video kimliği**. Adres yok, izin yok: her kimlik sırası geldiğinde
 * [ContentSource.streams] (`:gate` `GatedContentSource.streams`) ile yeniden çözülür ve
 * karar **o anda** verilir. Bu yüzden liste "önceden onaylanmış" değildir: kanal kuyruk
 * oynarken allowlist'ten çıkarılırsa o öğe atlanır (ADR-0001).
 *
 * ## Karar tablosu
 *
 * | Kapının cevabı | Davranış |
 * |---|---|
 * | `Denied(CHANNEL_NOT_ALLOWED)` | **Atla** (yayınla, sıradakine geç) |
 * | `Denied(BUDGET_EXHAUSTED / OUTSIDE_SCHEDULE / CHANNEL_BUDGET / NO_* / UNDECIDABLE)` | **Dur** |
 * | `Unavailable` / `NetworkUnavailable` | **Dur** (teknik arıza atlanmaz) |
 * | Liste bitti | **Dur**, hata yok: son karede kalır |
 *
 * Atlama, bütçe bitmişken listeyi sessizce taramak olurdu; bu yüzden yalnız **kanal izni**
 * atlanabilir bir gerekçedir.
 */
class PlaybackQueue(
    val ids: List<String>,
    startIndex: Int = 0,
) {
    init {
        require(ids.isNotEmpty()) { "kuyruk boş olamaz" }
        require(startIndex in ids.indices) { "startIndex aralık dışı: $startIndex" }
    }

    /** Şu an çözülecek öğenin indeksi. Yalnız ileri gider. */
    var index: Int = startIndex
        private set

    val size: Int get() = ids.size

    /**
     * Çözülen (şu an oynayan) öğeden **sonraki** video kimliği; liste bittiyse `null`.
     * Yalnız ön-hazırlama içindir (ADR-0027): karar/atlamayı değiştirmez, ikinci bir karar
     * noktası doğurmaz — prewarm yalnızca kapıdan geçen bir `streams()` çağrısıdır.
     */
    fun peekAfterCurrent(): String? = ids.getOrNull(index + 1)

    /** Sıradaki öğe var mı? `false` = liste bitti. Yalnız ileri gider: aynı indeks iki kez dönmez. */
    fun advance(): Boolean {
        if (index >= ids.lastIndex) return false
        index += 1
        return true
    }

    /**
     * İmleçten itibaren **oynatılabilir ilk** öğeyi arar.
     *
     * [resolve] kapıyı soran çağrıdır (serviste `ContentSource.streams`). [onSkip] atlanan
     * her öğe için **bir kez** çağrılır; sessiz atlama yok — çağıran bunu denetleyicilere
     * ve `PlaybackRuntime`'a yayınlar ("2. video atlandı").
     *
     * Döngü `ids.size` ile sınırlı: [index] her turda artar, yani art arda N atlama
     * listeyi bitirir. Aynı kimlik ikinci kez çözülmez.
     */
    fun step(
        resolve: (videoId: String) -> PlaybackOutcome,
        onSkip: (index: Int, videoId: String, reason: DenyReason) -> Unit,
    ): QueueStep {
        while (true) {
            val videoId = ids[index]
            val outcome = resolve(videoId)
            when (queueActionFor(outcome)) {
                QueueAction.PLAY -> return QueueStep.Play(index, videoId)
                QueueAction.SKIP -> {
                    onSkip(index, videoId, (outcome as PlaybackOutcome.Refused).reason)
                    if (!advance()) return QueueStep.Stop(null)
                }
                QueueAction.STOP -> return QueueStep.Stop(outcome)
            }
        }
    }
}

/** Kuyrukta bir adımın sonucu. */
sealed interface QueueStep {

    /** Öğe oynatılabilir: `index` 1 tabanlı sıra numarası için `+1` ile yazılır. */
    data class Play(val index: Int, val videoId: String) : QueueStep

    /** Dur. `outcome = null` → liste bitti (hata değil, son karede kalınır). */
    data class Stop(val outcome: PlaybackOutcome?) : QueueStep
}

/** Kapının cevabı kuyrukta ne yapar. */
enum class QueueAction {
    PLAY,
    SKIP,
    STOP,
}

/**
 * Karar tablosunun tek uygulaması.
 *
 * `Refused` **yalnızca** kapıdan gelir ([PlaybackOutcome.Refused] KDoc'u), yani burada
 * "kanal izni" ile "teknik arıza" karışmıyor. Teknik sonuçların hepsi `STOP`: atlama,
 * kullanıcıya "tekrar dene" fırsatı vermeden listeyi taramak olurdu.
 */
fun queueActionFor(outcome: PlaybackOutcome): QueueAction = when (outcome) {
    is PlaybackOutcome.Prepared -> QueueAction.PLAY

    is PlaybackOutcome.Refused -> when (outcome.reason) {
        // Tek atlanabilir gerekçe: video izinli kanallarda değil. Kuyruk kendini düzeltir.
        DenyReason.CHANNEL_NOT_ALLOWED -> QueueAction.SKIP
        // Bütçe/pencere/kurulum: bunlar listeyi taramakla geçmez — durulur.
        else -> QueueAction.STOP
    }

    is PlaybackOutcome.Unavailable -> QueueAction.STOP
    is PlaybackOutcome.SignInRequired -> QueueAction.STOP
    PlaybackOutcome.NetworkUnavailable -> QueueAction.STOP
}
