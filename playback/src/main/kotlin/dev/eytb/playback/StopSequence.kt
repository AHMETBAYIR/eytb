package dev.eytb.playback

import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor

/**
 * `MediaController` **dikişi** — `MediaController` `final`; JVM testi onu kuramıyor.
 * [Playback.Connection.stopAndRelease]'in denetleyiciye dokunduğu eylemler burada toplanır;
 * üretim adaptörü `Playback.kt`'te (`MediaControllerLink`), test sahtesi `StopFakes.kt`'te.
 */
internal interface ControllerLink {

    /** [Playback.ACTION_STOP]'u gönderir; dönen future komut servisçe işlenince tamamlanır. */
    fun sendStop(): ListenableFuture<SessionResult>

    /** Sessiz atlamayı açar/kapatır (oynatma kesilmez). */
    fun setSkipSilence(enabled: Boolean)
}

/** `ListenableFuture<MediaController>` dikişi — iki soru, iki kanca; hepsi **bloklamasız**. */
internal interface ControllerFuture {

    /** Bağlantı bitti mi (başarı ya da hata)? Ana thread'de sorulabilecek tek şey bu. */
    val isDone: Boolean

    /**
     * Bitmişse denetleyici; hatalı bitmişse `null`. **[isDone] `false` iken çağrılmaz**:
     * gerçek adaptör orada `future.get()` ile bekler, yani ana looper'ı kilitler (ANR).
     */
    fun completedOrNull(): ControllerLink?

    /** Bağlantı bitince (başarı ya da hata) [listener] koşar; çoktan bitmişse hemen. */
    fun whenComplete(listener: () -> Unit)

    /** Denetleyiciyi bırakır (`MediaController.releaseFuture`). */
    fun release()
}

/**
 * `Playback.Connection.stopAndRelease`'in gövdesi — **ana thread hiç beklemez**.
 *
 * Sözleşme (denetim P0, ANR):
 *
 * 1. Denetleyici hazırsa dizi hemen koşar; henüz bağlanmadıysa (hızlı Geri, kilit ekranı,
 *    yavaş servis bağlanması) future'a takılır ve **bağlanınca** koşar. Bekleyen bir
 *    future'ı ana looper'da `get()` ile okumak kilitlenmedir: tamamlanma da aynı looper'a
 *    gelir, yani bekleyen thread'i uyandıran kimse olmaz.
 * 2. Dizi = özel komut `ACTION_STOP`, sonra — komutun future'ı tamamlanınca — `release`.
 *    Komut **bırakmadan önce** gönderilir: erken bırakılan denetleyicinin komutu servise
 *    ulaşmaz (cihazda ölçüldü 2026-12-13: ses durdu ama bildirim kaldı). `ACTION_STOP`
 *    serviste `onConnect`'te **ilan edilir**; edilmeyen komutu Media3 sessizce düşürür.
 * 3. İstemci oynatıcıyı **durdurmaz**: durdurma servisin hunisinin işi ([StopFunnel]). Önce
 *    `stop()` yapılsaydı oynatıcı IDLE'a düşer, huninin yazımı `Skip` üretir ve **her normal
 *    çıkışta** son 10 saniye kaybolurdu (P1).
 * 4. Bağlantı hatalı biterse yalnız `release`.
 */
internal class StopSequence(
    private val future: ControllerFuture,
    private val afterCommand: Executor,
) {
    fun run() {
        // Hazırsa bugünkü yol; değilse future'a takılırız. `completedOrNull()` bekleyen bir
        // future'ı ana looper'da **asla** okumaz (sözleşme madde 1): orada `get()` ANR'dir.
        if (future.isDone) {
            onConnected(future.completedOrNull())
        } else {
            future.whenComplete { onConnected(future.completedOrNull()) }
        }
    }

    /** Dizinin kendisi — bağlantı bittiğinde (başarı: [link]; hata: `null`). Tek çağıran [run]. */
    private fun onConnected(link: ControllerLink?) {
        if (link == null) {
            future.release()
            return
        }
        // Komut **asynchronous**: denetleyiciyi hemen bırakırsak komut servise hiç ulaşmaz
        // (cihazda ölçüldü 2026-12-13: ses durdu ama bildirim kaldı). Bırakma, komutun
        // future'ı tamamlanınca yapılır (sözleşme madde 2). Öncesinde `stop()` **yok** (madde 3).
        val sent = runCatching { link.sendStop() }.getOrNull()
        if (sent == null) {
            future.release()
            return
        }
        sent.addListener({ future.release() }, afterCommand)
    }
}
