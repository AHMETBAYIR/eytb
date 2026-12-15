package dev.eytb

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi

/**
 * **Yaşam döngüsü** — uygulama arka plana düşünce oynatmayı durduran kenar.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Oynatmanın
 * kendisi `:playback`'te; burada yalnız **niyet** var ve tek bayrağın arkasında.
 */
internal class PlaybackHolder(private val c: AppContainer) {

    /**
     * **Arka planda oynatma izni.** Bugün `false`: uygulamadan çıkılınca ses durur.
     *
     * İleride eklenecek "arka planda oynat" düğmesi bunu `true` yapar; o zaman
     * [stopIfBackgroundDisallowed] hiçbir şey yapmaz. Tek bayrak, tek yer:
     * karar burada verilir, servis yalnızca niyeti uygular.
     */
    var backgroundPlaybackAllowed: Boolean = false

    /** Arka plana düşünce oynatmayı durdurur (izin yoksa). */
    fun stopIfBackgroundDisallowed() {
        if (backgroundPlaybackAllowed) return
        stopForReset()
    }

    /** Arka plan izninden **bağımsız** durdurma: sıfırlamada ses kalmamalı. */
    @OptIn(UnstableApi::class)
    fun stopForReset() {
        runCatching {
            c.context.startService(
                android.content.Intent(c.context, dev.eytb.playback.PlaybackService::class.java)
                    .setAction(dev.eytb.playback.Playback.ACTION_STOP),
            )
        }
    }
}
