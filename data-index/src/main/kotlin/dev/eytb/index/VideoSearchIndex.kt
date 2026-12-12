package dev.eytb.index

import dev.eytb.gate.VideoSummary
import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId

/** Bir kanalın indeks durumu. */
enum class IndexState {
    /** Hiç indekslenmedi. */
    MISSING,

    /** İndeksleme sürüyor; kısmi sonuç var. */
    INDEXING,

    /** Hedef derinliğe ulaşıldı. */
    READY,

    /** Son deneme başarısız (kaynak hatası, oran sınırı). */
    FAILED,
}

/**
 * Yerel arama indeksi ve video→kanal eşlemesi.
 *
 * İki işi var:
 * 1. **Arama**: çocuğun araması yalnızca **kanal allowlist** içindeki videolarda, yerel
 *    indeksten yapılır (ADR-0003). YouTube'un içerik araması hiç çağrılmaz.
 * 2. **Kapıya yetki**: [verifiedChannelOf] bir videonun sahibini **teyitli** olarak
 *    biliyorsa, **içerik kapısı** ağ isteği yapmadan ret verebilir.
 *
 * Güvenlik notu: bu arayüz **yalnızca ret yönünde** yetkilidir. Teyitli bir satır
 * "bu video şu kanala ait" der; izin vermek için tek başına yeterli değildir — izin
 * her zaman oynatma anında `streams().channelId` ile çapraz kontrol edilir.
 */
interface VideoSearchIndex {

    /** **kanal allowlist** içindeki videolarda yerel arama. Boş sorgu boş liste döner. */
    fun search(query: String, limit: Int = 30): List<VideoSummary>

    /**
     * Videonun sahibi **teyitli** olarak biliniyorsa kanal kimliği; aksi hâlde `null`.
     *
     * `null` "izin var" demek değildir: kapı o zaman ağdan öğrenmek zorundadır.
     */
    fun verifiedChannelOf(video: VideoId): ChannelId?

    /** Videoları indeksler. `verified` yalnızca kanal kimliği oynatıcı yanıtından geldiyse `true`. */
    fun upsert(channel: ChannelId, videos: List<VideoSummary>, verified: Boolean)

    /** Kanal allowlist'ten çıktığında satırlarını siler (tek işlemde). */
    fun removeChannel(channel: ChannelId)

    fun state(channel: ChannelId): IndexState
}
