package dev.eytb.index.room

import dev.eytb.index.backfill.BackfillProgress
import dev.eytb.index.backfill.BackfillState
import dev.eytb.policy.ChannelId

/**
 * Bir kanalın **tarama durumu**, arayüz için sadeleştirilmiş hâli (ticket 29).
 *
 * Ebeveyn ekranı bunu okur ve tek satıra çevirir ("Ayşe: 120/500 video indeksleniyor").
 * Durum metni (`index_state`) burada **tipe** dönüşmüş: arayüz SQL metinlerine bakmaz,
 * bilinmeyen metin `PENDING` sayılır (yani asla "hazır" değildir).
 *
 * @param running şu anda bu kanal için tarama sürüyor mu — **depoda değil bellekte**;
 *   süreç ölürse kaybolur, doğru olan da bu (iş bitmiştir, satırlar durur).
 * @param bounded hedef sınıra ulaşıldı: kanalda **daha eski videolar olabilir**. Arayüz
 *   bunu yazmak zorunda — sessiz kesme yok (ticket 29 maddesi).
 */
data class ChannelSweep(
    val channel: ChannelId,
    val name: String,
    val state: BackfillState,
    /** Gerçekten indekslenmiş satır sayısı. Kanalın **toplam** video sayısı değil. */
    val indexedCount: Int,
    /** Plan sınırı (varsayılan [dev.eytb.index.backfill.BackfillRules.DEFAULT_DEPTH]). */
    val target: Int,
    /** Konumsal duvar: görülen en eski video. `null` = hiç sayfa okunmadı. */
    val lastSeenVideoId: String?,
    /** Son geçişte görülen en yeni video. */
    val newestVideoId: String?,
    /** Duvara kadar okunmuş sayfa sayısı. */
    val sweptPages: Int,
    /** Son geçiş bozuk bir sayfa gördü: indeks **kısmi**. */
    val degraded: Boolean,
    val lastSweepAt: Long?,
    val error: String?,
    val running: Boolean = false,
) {
    val bounded: Boolean
        get() = state == BackfillState.READY && indexedCount >= target

    val ready: Boolean get() = state == BackfillState.READY

    companion object {
        fun of(progress: BackfillProgress, name: String, running: Boolean): ChannelSweep = ChannelSweep(
            channel = progress.channel,
            name = name,
            state = progress.state,
            indexedCount = progress.indexedCount,
            target = progress.target,
            lastSeenVideoId = progress.lastSeenVideoId,
            newestVideoId = progress.newestVideoId,
            sweptPages = progress.sweptPages,
            degraded = progress.degraded,
            lastSweepAt = progress.lastRefreshAt,
            error = progress.error,
            running = running,
        )
    }
}
