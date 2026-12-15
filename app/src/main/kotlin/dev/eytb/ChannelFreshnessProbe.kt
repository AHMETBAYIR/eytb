package dev.eytb

import dev.eytb.gate.ChannelFeed
import dev.eytb.policy.ChannelId
import java.time.Instant

/**
 * **Kanallar sekmesi tazelik probu** (ticket 25) — önce RSS, yoksa extractor yedeği.
 *
 * Eski yol her kanal için `latestUploads(id, max = 1)` çağırıyordu: kanal sayfası +
 * InnerTube (`ChannelInfo.getInfo` + `ChannelTabInfo.getInfo`), yüzlerce KB ve birden
 * çok istek — üstelik yalnız `firstOrNull()?.uploadedAt` için. Yeni yol aynı anı RSS
 * akışından okur: tek GET, ~5 KB, extractor yok ([dev.eytb.gate.ChannelFeedSource]).
 *
 * ## Yedek ve hata semantiği (ekran bozulmasın)
 *
 * - RSS `null` (ağ/HTTP/ayrıştırma hatası) **veya** boş video listesi → eski
 *   [fallback] çağrılır; RSS'in yokluğu ekran için hata değildir.
 * - RSS yeni bir video verirse (tarihi `null` olsa bile) extractor'a **hiç gidilmez**:
 *   tarih bilinmiyorsa uydurulmaz, `null` başarı olarak döner (anlık görüntüdeki kural).
 * - Prob atarsa (RSS sözleşme dışı istisna fırlatırsa ya da yedek extractor atarsa)
 *   sonuç `Result.failure` olur — eski davranışın aynısı: çağıran `failures++` yapar,
 *   `stale = true` olur ve satır son bilinen anlık görüntüye düşer.
 *
 * Saf sınıf: ağ/Compose/Android yok, lambdalarla enjekte edilir; bu yüzden emülatörsüz
 * test edilir (`ChannelFreshnessProbeTest`).
 */
internal class ChannelFreshnessProbe(
    /** RSS tazelik kaynağı ([AppContainer.channelFeedSource]). */
    private val feed: (ChannelId) -> ChannelFeed?,
    /** Eski yol: `content.latestUploads(id, max = 1).firstOrNull()?.uploadedAt`. */
    private val fallback: (ChannelId) -> Instant?,
) {
    fun probe(channel: ChannelId): Result<Instant?> =
        runCatching {
            val newest = feed(channel)?.videos?.firstOrNull()
            if (newest != null) newest.publishedAt else fallback(channel)
        }
}
