package dev.eytb.auth

import java.time.Duration
import java.time.Instant

/**
 * **Ebeveyn modu**'nun ne zaman kendiliğinden kapanacağı.
 *
 * Uygulama arka plana düştüğünde "uzakta kalma" anı kaydedilir; döndüğünde bu süre
 * eşiği aştıysa ebeveyn modu kapanır. Amaç: açık bırakılmış uygulamayı eline alan
 * çocuğun ayarlara ulaşamaması.
 *
 * Not: oynatma servisi arka planda çalışsa bile bu kural geçerlidir — müzik çalıyor olması
 * ebeveyn modunu açık tutmamalı.
 */
object RelockPolicy {

    /** Bu süreden uzun uzakta kalma ebeveyn modunu kapatır. */
    val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(60)

    /**
     * `awaySince` null ise uygulama hiç arka plana düşmemiş demektir: kilitlenmez.
     */
    fun shouldRelock(
        awaySince: Instant?,
        now: Instant,
        timeout: Duration = DEFAULT_TIMEOUT,
    ): Boolean {
        if (awaySince == null) return false
        val away = Duration.between(awaySince, now)
        return away >= timeout
    }
}
