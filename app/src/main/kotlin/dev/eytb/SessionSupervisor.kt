package dev.eytb

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import dev.eytb.playback.BudgetPersister
import dev.eytb.playback.EnforcementVerdict
import dev.eytb.playback.PlaybackEnforcer
import dev.eytb.playback.PlaybackOutcome
import dev.eytb.playback.PlaybackRuntime
import dev.eytb.playback.SessionAccountant
import dev.eytb.playback.SessionState
import dev.eytb.playback.toOutcome
import dev.eytb.policy.DenyReason
import dev.eytb.policy.TrustedClock

/**
 * Uygulamanın **tek** muhasebe ve karar döngüsü.
 *
 * ## Neden uygulamada, serviste değil
 *
 * **Günlük bütçe** artık uygulamada geçirilen süreyi ölçüyor: feed'de gezinmek de sayılır.
 * Servis yalnızca oynatma sürerken yaşar ve uygulamanın önplanda olup olmadığını bilmez;
 * muhasebeyi oraya koymak "gezinme bedava" kuralını geri getirirdi. Üstelik kilit kararı
 * bir video için değil **uygulama** için verilir.
 *
 * ## Bir tur (saniyede bir)
 *
 * 1. **Ölç.** [SessionAccountant]'a üç girdi verilir: önplan, ses, kanal. Süre, oynatıcı
 *    konumundan değil `elapsedRealtime()` farkından gelir.
 * 2. **Karar ver.** Önce kanalsız (**kilit**) karar, sonra — oynatma sürüyorsa — kanal
 *    kararı. Sıra bilinçli: bütçe, *bu saniyeye kadar* ölçüldükten sonra sorulur.
 * 3. **Uygula.** Ret → `PlaybackRuntime.requestStop` (tek `ExoPlayer` serviste) + kilit
 *    durumu. Karar yolundaki arıza da durdurur (fail-closed) ama "izin yok" demez.
 * 4. **Yaz.** 60 saniyede bir defter + saat çıpası tek işlemde ([BudgetPersister]).
 *
 * ## Döngü ne zaman döner
 *
 * `önplan ∨ ses`. İkisi de yoksa sayaç durur (pil) — ve zaten sayılacak bir şey de yoktur.
 * Ebeveyn modu açıkken ve kilit ekranı görünürken **sayılmaz**: ölçülen şey çocuğun
 * uygulamada geçirdiği süredir, velinin ayar kurcalaması ya da kilitli bir ekran değil.
 *
 * ## İş parçacığı
 *
 * Kendi `HandlerThread`'inde döner: politika okuması (SharedPreferences, defter, saat)
 * arayüz thread'ini bekletmemeli. Kilit durumu main thread'e post edilir; Compose yalnızca
 * oradaki `mutableStateOf`'u okur.
 */
internal class SessionSupervisor(
    private val accountant: SessionAccountant,
    private val persister: BudgetPersister,
    private val enforcer: PlaybackEnforcer,
    private val clock: TrustedClock,
    private val onLockChanged: (DenyReason?) -> Unit,
    /** Önplan **ve** çocuk modu: ebeveyn modu açıkken süre yazılmaz. */
    private val countsAsChildForeground: () -> Boolean,
    private val elapsedNow: () -> Long = { SystemClock.elapsedRealtime() },
    private val flushIntervalMs: Long = FLUSH_INTERVAL_MS,
    /** Sıfırlamada kapanan süreç ömrülük geç yazma kapısı (`ResetGate`). */
    private val writeGate: ResetGate = ResetGate.process,
) {

    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    @Volatile
    private var running = false

    /** `shutdown()` sonrası: süpervizör bir daha **hiçbir** defter yazması başlatmaz. */
    @Volatile
    private var closed = false

    /**
     * Ham önplan bayrağı — **kilitliyken de** true.
     *
     * Döngünün yaşama koşulu bu, "sayılıyor mu" değil: kilit ekranı açıkken sayım durur
     * ama döngü durursa kilit **bir daha açılmaz** (cihazda tam bu oldu: ebeveyn süreyi
     * uzattı, ekran "kurulum tamamlanmamış"ta dondu). Sayım için dar koşul
     * [countsAsChildForeground].
     */
    @Volatile
    private var visible = false

    private var lastFlushAt = 0L

    /** `null` = serbest. Arayüz bu değeri kilit ekranı için okur. */
    @Volatile
    var lockReason: DenyReason? = null
        private set

    fun start() {
        if (running) return
        val worker = HandlerThread("eytb-session").apply { start() }
        thread = worker
        handler = Handler(worker.looper)
        running = true
        // İlk turda hemen yaz: çıpa diske düşsün, ilk ölüm sınırsız bir boşluk bırakmasın.
        lastFlushAt = elapsedNow() - flushIntervalMs
        handler?.post(tick)
    }

    /** Yaşam döngüsü kenarı: önplan değişti. */
    fun onVisibilityChanged(isVisible: Boolean) {
        visible = isVisible
        poke()
    }

    /** Dışarıdan dürtme: ayar değişti, oynatma kenarı geldi. */
    fun poke() {
        if (!running) return
        handler?.removeCallbacks(tick)
        handler?.post(tick)
    }

    /**
     * Kenar yazması: uygulama arka plana düşerken / ekran kapanırken.
     *
     * Android ölümden önce hiçbir geri çağrıyı garanti etmez, ama `ON_STOP` en son
     * fırsattır: o anki durumu örnekle, aralığı kapat, diske yaz.
     */
    fun flushNow(reason: String = "kenar") {
        if (closed) return
        val worker = handler
        if (running && worker != null) {
            worker.post {
                if (closed) return@post
                sample()
                flush(reason)
            }
        } else {
            flush(reason)
        }
    }

    /**
     * Durdurma **serttir**: kapı kapanır (uçuştaki yazmayı bekler), kuyruktaki mesajlar
     * atılır ve iş parçacığı `quitSafely` değil `quit` ile bırakılır. `quitSafely` bekleyen
     * flush mesajlarını çalıştırıp silinmiş defteri geri yaratabilirdi.
     */
    fun shutdown() {
        closed = true
        writeGate.close()
        running = false
        handler?.removeCallbacks(tick)
        handler?.removeCallbacksAndMessages(null)
        thread?.quit()
        thread = null
        handler = null
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running || closed) return

            val now = elapsedNow()
            sample()
            evaluate()

            if (now - lastFlushAt >= flushIntervalMs) flush(reason = "60 s")

            // Yaşama koşulu **görünürlük**: kilitliyken sayılmaz ama döngü döner, yoksa
            // kilit bir daha açılmazdı. Ne önplan ne ses varsa döngü durur (pil).
            if (visible || PlaybackRuntime.isPlaying) {
                handler?.postDelayed(this, TICK_MS)
            }
            // Ne önplan ne ses: döngü durur. `poke()` (yaşam döngüsü) ya da oynatma
            // kenarı (PlaybackRuntime dinleyicisi) yeniden başlatır.
        }
    }

    /** Üç girdiyi okuyup muhasebeye verir: önplan, ses, kanal. */
    private fun sample() {
        val state = SessionState(
            foreground = countsAsChildForeground(),
            audioPlaying = PlaybackRuntime.isPlaying,
            channel = PlaybackRuntime.playingChannel,
        )

        // Kenar logu: cihaz kanıtında "hangi saniyede ne sayıldı" sorusunun tek cevabı.
        if (state != lastState) {
            lastState = state
            Log.i(
                TAG,
                "durum: önplan=${state.foreground} ses=${state.audioPlaying} " +
                    "kanal=${state.channel?.value ?: "-"} sayılıyor=${state.counting}",
            )
        }

        accountant.onState(state)
        accountant.tick()
    }

    /** Son örneklenen durum — yalnızca kenar logu için. */
    private var lastState: SessionState? = null

    private fun evaluate() {
        val session = enforcer.checkSession()
        val reason = (session as? EnforcementVerdict.Denied)?.reason
        publishLock(reason)

        if (session !is EnforcementVerdict.Continue) {
            // Ret de arıza da oynatmayı durdurur; arıza "izin yok" diye gösterilmez.
            stop(session)
            return
        }

        // Seans serbest: oynayan içeriğin kanalı hâlâ izlenebilir mi (allowlist + bütçe)?
        val channel = PlaybackRuntime.playingChannel ?: return
        val verdict = enforcer.check(channel)
        if (verdict.stopsPlayback) stop(verdict)
    }

    private fun stop(verdict: EnforcementVerdict) {
        val outcome = verdict.toOutcome() ?: return
        PlaybackRuntime.requestStop(outcome)
    }

    private fun publishLock(reason: DenyReason?) {
        if (lockReason == reason) return
        lockReason = reason
        Log.i(TAG, "kilit: ${reason?.name ?: "serbest"}")

        // Kilidin açılması/kapanması bir kenardır: hemen yaz, force-stop dakika affetmesin.
        flush(reason = "kilit kenarı")
        onLockChanged(reason)
    }

    private fun flush(reason: String) {
        if (closed) return
        lastFlushAt = elapsedNow()
        val snapshot = clock.tick().instant
        val wrote = writeGate.guard {
            runCatching { persister.flush(snapshot) }
                .onFailure { Log.e(TAG, "bütçe yazılamadı", it) }
                .getOrDefault(false)
        } ?: false

        if (!wrote) return
        Log.i(
            TAG,
            "bütçe yazıldı ($reason): tüketilen=${accountant.snapshot().billedMillis}ms " +
                "oturum, kilit=${lockReason?.name ?: "serbest"}",
        )
    }

    companion object {
        private const val TAG = "EytbSession"

        /** Durdurma gecikmesi ≈ bir tur. Bütçe dakika cinsinden: bu gecikme alt sınır. */
        const val TICK_MS: Long = 1_000L

        /**
         * Kayıp sınırı. Daha sık yazmak pil harcar, daha seyrek yazmak force-stop başına
         * 60 s'den fazla kazandırır. Kırpıntı da aynı yazmaya girdiği için toplam kayıp
         * bu sayıyla sınırlıdır (2 dk değil).
         */
        const val FLUSH_INTERVAL_MS: Long = 60_000L
    }
}
