package dev.eytb

import android.util.Log
import dev.eytb.gate.PlaylistFilterReceipt

/**
 * Kapının **liste süzgeci makbuzları** (ticket 36) — son [capacity] kayıt, bellek içinde.
 *
 * ## Neden var
 *
 * ADR-0007'nin iddiası "allowlist dışı kanalın videosu listede **görünmez**". Bunu ancak
 * *süzgecin gerçekten çalıştığı* gösterilerek kanıtlanır: kaynaktan 3 öğe gelip 2'si
 * arayüze çıktıysa süzgeç koşmuştur. Arayüz bu sayıları göstermez (sessiz gizleme);
 * makbuz yalnız `:gate`'in `PlaylistFilterSink`'iyle buraya düşer ve hata ayıklama
 * köprüsünden (`op channel-playlists`) okunur.
 *
 * ## Neden kalıcı değil
 *
 * Bir tanı kaydı, kullanıcı verisi değil: süreç ölürse kaybolması sorun değil. Diske yazmak
 * `:gate`'in "yan etki karar değiştirmez" sözleşmesini disk hatalarına bağlardı.
 */
internal class PlaylistFilterLog(private val capacity: Int = 24) {

    private val receipts = ArrayDeque<PlaylistFilterReceipt>()

    /** `@Synchronized`: yazma IO thread'inde, okuma köprü thread'inde. */
    @Synchronized
    fun record(receipt: PlaylistFilterReceipt) {
        receipts.addLast(receipt)
        while (receipts.size > capacity) receipts.removeFirst()
    }

    @Synchronized
    fun recent(): List<PlaylistFilterReceipt> = receipts.toList()

    companion object {
        private const val TAG = "EytbPlaylistFilter"

        /**
         * Cihaz kanıtı: her liste açılışında tek satır.
         *
         * `filtered=true` süzgecin **en az bir öğeyi düşürdüğü** anlamına gelir. Satır ham
         * içerik taşımıyor (kimlik, sayı) — logcat'e video adı yazmıyoruz.
         */
        fun log(receipt: PlaylistFilterReceipt) {
            Log.i(
                TAG,
                "liste=${receipt.playlistId} gelen=${receipt.total} kalan=${receipt.kept} " +
                    "suzuldu=${receipt.filtered}",
            )
        }
    }
}
