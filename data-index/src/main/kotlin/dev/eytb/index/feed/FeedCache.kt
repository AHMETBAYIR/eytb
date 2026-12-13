/*
 * Kaynak: Flow (GPL-3.0), ui/screens/home/HomeFeedCache.kt (60 satır)
 * eytb'ye uyarlanmıştır: anahtar (allowlist + profil + geçmiş) eklendi, `filterOut`
 * çıkarıldı — anahtar allowlist'i zaten içeriyor. eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
 */
package dev.eytb.index.feed

import dev.eytb.policy.ChannelId
import java.time.Instant

/**
 * **Süreç ömürlü** akış önbelleği.
 *
 * Flow'da varlık sebebi "sekme değişince ağ isteği tekrar etmesin"di. Bizde ağ isteği
 * zaten yok; kalan sebep aynı: `ChildFeed` bileşimden çıkıp geri geldiğinde (sekme
 * değişimi) yerel indeks sorgusu + sıralama tekrar koşmasın. TTL 30 dakika — Flow'un
 * süresi; süre dolarsa bir sonraki girişte tazelenir.
 *
 * ## Neden `filterOut` **kopyalanmadı**
 *
 * Flow'un `filterOut(channelId)` metodu, engellenen kanalın kartlarını ağ turu beklemeden
 * önbellekten siler. Bizde böyle bir anahtar var: [keyOf] allowlist'i, profili, geçmiş
 * parmak izini ve indeksteki video sayısını içeriyor. Kanal allowlist'ten çıktığı an
 * anahtar değişir, giriş **kendiliğinden** geçersiz olur. İkinci bir silme yolu yazmak,
 * "hangi yol gerçek kaynak" sorusunu ikiye bölerdi.
 *
 * ## Neden anahtar bu kadar geniş
 *
 * Önbellek bir *kolaylık*; yanlış giriş ise bir **hata**. Bedeli ucuz olanı seçtik:
 * anahtara giren her şey değiştiğinde yeniden kur. Parmak izleri (geçmiş satır sayısı +
 * en son izleme anı + bitirilmiş sayısı) tam eşitlik değil, kasten kaba; bir video
 * yarıda→bitmiş geçerse `lastWatchedAt` değişir ve anahtar düşer.
 */
object FeedCache {

    private const val CACHE_TTL_MS = 30L * 60L * 1000L

    private data class Entry(
        val key: String,
        val lanes: FeedLanes,
        val atMs: Long,
    )

    @Volatile
    private var entry: Entry? = null

    /** Anahtar tutuyor **ve** süre dolmadıysa bölmeler; aksi hâlde `null`. */
    fun get(
        key: String,
        now: Instant,
    ): FeedLanes? {
        val current = entry ?: return null
        if (current.key != key) return null
        if (now.toEpochMilli() - current.atMs >= CACHE_TTL_MS) return null
        return current.lanes
    }

    fun put(
        key: String,
        lanes: FeedLanes,
        now: Instant,
    ) {
        entry = Entry(key, lanes, now.toEpochMilli())
    }

    fun clear() {
        entry = null
    }

    /**
     * Önbellek anahtarı — **tamamı yerel** veriden, ağ yok.
     *
     * @param profile aktif profil (ADR-0006: sıralama profil başına; iki çocuk aynı
     *   önerileri görmemeli).
     * @param allowList aktif profilin izinli kanalları; **sıralı** yazılıyor ki aynı küme
     *   her zaman aynı anahtarı üretsin.
     * @param history profilin izleme sinyalleri (kaba parmak izi).
     * @param indexVideoCount indeksteki **cihaz** satır sayısı: tarama yeni video
     *   eklediğinde değişir, yani akış kendini tazeler (bayat "yeni video yok" olmasın).
     */
    fun keyOf(
        profile: String,
        allowList: Collection<ChannelId>,
        history: List<WatchSignal>,
        indexVideoCount: Int,
    ): String {
        val channels = allowList.map { it.value }.sorted().joinToString("+")
        val lastSeen = history.maxOfOrNull { it.lastWatchedAt.epochSecond } ?: 0L
        val finished = history.count { it.state == WatchState.FINISHED }
        return "p=$profile;a=$channels;h=${history.size}:$lastSeen:$finished;i=$indexVideoCount"
    }
}
