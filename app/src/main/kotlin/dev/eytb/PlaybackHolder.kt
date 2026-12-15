package dev.eytb

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import dev.eytb.playback.PlaybackRuntime

/**
 * **Yaşam döngüsü** — uygulama arka plana düşünce oynatmayı durduran kenar.
 *
 * Neden ayrı sınıf: hub dosya yerine tek sahipli küçük dosya (ticket 64). Oynatmanın
 * kendisi `:playback`'te; burada yalnız **niyet** var ve tek bayrağın arkasında.
 */
internal class PlaybackHolder(private val c: AppContainer) {

    /**
     * **Arka planda oynatma izni** (ticket 84, ADR-0013) — arka planda **yalnız ses**.
     *
     * Oynatıcıdaki "Arka planda oynat" düğmesi açar; oynatma başına geçerlidir, kalıcı
     * değildir. Tek durum [PlaybackRuntime.backgroundAudioActive]'tir: servis de aynı
     * bayrağı okuyup yeni oynatma/bitiş/durdurmada sıfırlar. Burada yalnız yönlendirme
     * var ki iki ayrı gerçek olmasın.
     */
    var backgroundPlaybackAllowed: Boolean
        get() = PlaybackRuntime.backgroundAudioActive
        set(value) {
            PlaybackRuntime.setBackgroundAudioActive(value)
        }

    /** Arka plana düşünce oynatmayı durdurur (izin yoksa). */
    fun stopIfBackgroundDisallowed() {
        if (backgroundPlaybackAllowed) return
        stopForReset()
    }

    /** Arka plan izninden **bağımsız** durdurma: sıfırlamada ses kalmamalı. */
    @OptIn(UnstableApi::class)
    fun stopForReset() {
        // Sıfırlama düğmeyi de kapatır: eski oynatmanın arka plan izni yeni oynatmaya geçmez.
        PlaybackRuntime.resetBackgroundAudio()
        runCatching {
            c.context.startService(
                android.content.Intent(c.context, dev.eytb.playback.PlaybackService::class.java)
                    .setAction(dev.eytb.playback.Playback.ACTION_STOP),
            )
        }
    }
}
