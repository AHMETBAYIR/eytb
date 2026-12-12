package dev.eytb.index.room

import dev.eytb.policy.ChannelId

/**
 * Kapının bir video hakkındaki **sahip** bilgisi.
 *
 * # Yetki yönü: yalnızca RET
 *
 * Bu tip bilinçli olarak *izin* ifade edemez. [Verified] bir satır şu anlama gelir:
 * "bu videonun sahibi, oynatma yanıtından öğrenildiği kadarıyla şu kanal". Bu bilgi
 * iki şeyi **yapar** ve bir şeyi **yapmaz**:
 *
 * - **Yapar:** kanal allowlist'te değilse **hiç ağ isteği atmadan** reddetmek
 *   (user story 29/30) ve çevrimdışıyken karar verebilmek (ADR-0001'in indirme maddesi).
 * - **Yapmaz:** oynatmayı **başlatmak**. Allowlist'te olan bir kanal için bile
 *   oynatma yalnızca `delegate.streams(videoId).channelId` + `PolicyEngine.decide(...)`
 *   ile açılır; kaynak yanıtı ile bu satır çelişirse video **reddedilir**.
 *
 * Sebep (`docs/research/ticket-06-local-index.md` §7.2, §7.6): indeks bir *harita*dır,
 * izin kaynağı değildir. Yetki `:policy`'de tek yerde kalır. Ters yönde bir hata
 * (izinsiz oynatma) yanlış atıfla mümkün olurdu; `owner_verified` bayrağı yalnızca
 * oynatıcı yanıtından yazıldığı için o kapı kapalıdır.
 *
 * Bu yüzden [Verified.authorisesPlayback] **her zaman `false`**: gelecekteki bir okuyucu
 * "indekste var, oynat" kısayolunu ancak bunu açıkça silerek yazabilir.
 */
sealed interface Ownership {

    /** Sahip, oynatma yanıtından **teyitli**. Yalnız ret yönünde yetkili. */
    data class Verified(val channelId: ChannelId) : Ownership {
        /** Sabit `false` — bkz. sınıf dokümanı. Bir izin bayrağı değil, bir hatırlatma. */
        val authorisesPlayback: Boolean get() = false
    }

    /**
     * Sahip bilinmiyor (ya da yalnızca kanal listesinden biliniyor, teyitsiz).
     *
     * Kapı bu durumda ağdan öğrenmek zorunda; çevrimdışıysa **reddeder** (fail-closed).
     */
    data object Unknown : Ownership
}
