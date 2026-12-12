package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId

/**
 * Bir bayt aralığı — DASH manifestinin `SegmentBase@indexRange` / `Initialization@range`
 * alanlarıyla **ve** HTTP `Range` başlığıyla aynı gösterim: iki uç da dahildir.
 *
 * Var olma sebebi: oynatıcı tek bir MP4 dosyasını baştan sona indirmez; önce indeksi
 * (`sidx`), sonra başlatma segmentini, sonra tek tek medya segmentlerini ister. Hangi
 * baytların istendiği manifestten öğrenilir, dolayısıyla aralıklar DTO'da taşınmalı.
 */
data class ByteRange(val start: Long, val endInclusive: Long) {
    init {
        require(start >= 0) { "bayt aralığı başlangıcı negatif: $start" }
        require(endInclusive >= start) { "bayt aralığı ters: $start-$endInclusive" }
    }

    val length: Long get() = endInclusive - start + 1

    /** HTTP `Range` başlık değeri: `bytes=start-end` (iki uç dahil). */
    fun toHttpRangeHeader(): String = "bytes=$start-$endInclusive"

    override fun toString(): String = "$start-$endInclusive"
}

/**
 * Tek bir medya parçası (ses **veya** video) — bir DASH `Representation`'ı üretmeye yeter.
 *
 * Bu tür, extractor'ın `ItagItem`'ının **oynatmak için gereken** alanlarının izdüşümüdür;
 * extractor tipi `:gate`'e giremez (`:gate` hem Android'siz hem extractor'sız kalmalı, ADR-0001).
 * `itag`, `mimeType`, `codecs`, `bitrate` ve bayt aralıkları manifest üretmek için şarttır;
 * `width/height/fps` video, `sampleRate/channels` ses için doldurulur.
 *
 * `initRange` ve `indexRange` **zorunludur**: bir `VideoStreams` nesnesi varsa oynatılabilir
 * demektir. Aralıkları olmayan bir akış DASH manifestine çevrilemez, yani sessizce
 * "oynatılamaz bir DTO" üretmek yerine kaynak hata fırlatır.
 */
data class StreamTrack(
    val url: String,
    val itag: Int,
    val mimeType: String,
    val codecs: String,
    /** Tepe bit hızı (bit/s); DASH `Representation@bandwidth`. */
    val bitrate: Int,
    /** Extractordan gelen yaklaşık süre; `null` = bilinmiyor (manifest üreticisi videonun süresine düşer). */
    val durationMs: Long?,
    /** `Initialization@range`: `moov`/`ftyp` başlatma segmenti. */
    val initRange: ByteRange,
    /** `SegmentBase@indexRange`: `sidx` kutusu. Segment sınırları buradan okunur. */
    val indexRange: ByteRange,
    /** Ses akışları için `false`, video akışları için `true` (YouTube'da muxed akış yok). */
    val isVideoOnly: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val sampleRate: Int = 0,
    val channels: Int = 0,
)

/**
 * Oynatılabilir akışlar. `channelId` burada taşınır çünkü **içerik kapısı**'nın
 * kararını verebilmesi için videonun hangi kanala ait olduğunu bilmesi gerekir —
 * ve bu bilgi yalnızca kaynaktan gelebilir.
 *
 * **Neden manifest metni burada, `ContentSource` üzerinde ayrı bir metot değil:**
 *
 * 1. Ölçüm (`docs/research/ticket-07-playback.md` §1.1): bir extraction 1.6–1.9 s ve 6 HTTP
 *    çağrısı. Ayrı bir `dashManifests(video)` metodu ya ikinci bir extraction (her oynatmada
 *    2× maliyet) ya da `:gate` içinde URL ömrüne bağlı bir önbellek demek olurdu.
 * 2. Manifest, URL'nin **kendisinden** üretilir; ikisi aynı nesnede durunca "taze URL +
 *    bayat manifest" uyumsuzluğu temsil edilemez. `expire` altı saat olduğu için bayat
 *    manifest gerçek bir risk (bkz. §5.3).
 * 3. ADR-0001: kapının koruduğu yüzey ne kadar dar olursa o kadar iyi. İkinci bir akış
 *    metodu `GatedContentSource`'a ikinci bir fail-closed yükümlülüğü eklerdi; tek metot
 *    tek karar noktası demek.
 *
 * `:gate` Android'siz ve extractor'sız kalır: burada yalnızca `String` ve sayılar var,
 * Media3/DASH tipi yok. Manifesti Media3'ün anlayacağı biçime çevirmek oynatıcı modülünün,
 * metni üretmek `:data-extractor`'ın işi.
 */
data class VideoStreams(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val audio: StreamTrack,
    val video: StreamTrack,
    /** Ses parçası için tek `Representation`'lı DASH MPD metni. */
    val audioDashManifest: String,
    /** Video parçası için tek `Representation`'lı DASH MPD metni. */
    val videoDashManifest: String,
) {
    /**
     * Eski düz alanlar korunur: `:gate`'in dışındaki kod ve testler adresleri böyle okuyor.
     * Türetilmiş özellik oldukları için `audio`/`video` ile asla çelişemezler.
     */
    val audioUrl: String get() = audio.url
    val videoUrl: String get() = video.url
}

/** Akışta/arama sonucunda görünen video özeti. */
data class VideoSummary(
    val videoId: VideoId,
    val channelId: ChannelId,
    val title: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    /**
     * Shorts mu? **`null` = bilinmiyor.**
     *
     * `false` "bilinmiyor" anlamına gelmez: kanal akışı ve ilgili videolar `lockupViewModel`
     * üzerinden ayrıştırılıyor ve o yolda `isShortFormContent()` override edilmemiş,
     * yani arayüz varsayılanı `false` dönüyor — shorts olsalar bile. Bu yüzden burada üç
     * değer var. `true` yalnızca gerçekten teyit edildiğinde yazılır.
     */
    val isShort: Boolean?,
)

/** Kanal künyesi; **ebeveyn modu**'nda kanal eklerken kullanılır. */
data class ChannelSummary(
    val channelId: ChannelId,
    val name: String,
    val avatarUrl: String?,
)

/**
 * Kanal akışı için opak imleç. İçeriği kaynağa aittir; eytb yorumlamaz.
 *
 * Var olma sebebi: InnerTube sayfalama **continuation token**'ı ile yürür, sayfa
 * numarasıyla değil. `page = 5` demek beş istek harcayıp yine token'ı bilmemek demektir.
 */
class UploadsCursor(
    val url: String,
    val ids: List<String>,
    val token: ByteArray,
)

/** Bir kanal akışı sayfası. */
data class UploadsPage(
    val items: List<VideoSummary>,
    /** `null` ise kanalın sonuna gelindi. */
    val next: UploadsCursor?,
    /** Sayfa kısmen ayrıştırıldı: öğeler var ama hatalar da var. */
    val degraded: Boolean = false,
)

/**
 * İçeriğe giden **tek** arayüz.
 *
 * Uygulamanın hiçbir yeri extractor'a doğrudan dokunmaz; her içerik okuması buradan
 * geçer ve gerçek uygulamanın üstünde [GatedContentSource] durur (ADR-0001). Bu
 * arayüzün extractor'dan bağımsız olması bilinçlidir: kapı, Android'siz test edilebilsin.
 */
interface ContentSource {

    /**
     * Bir kanalın videoları. `cursor = null` ilk sayfayı ister.
     *
     * İmleç tabanlıdır çünkü kaynak continuation token'ı kullanıyor; sayfa numarası
     * ile ifade edilemez.
     */
    fun channelUploads(channel: ChannelId, cursor: UploadsCursor? = null): UploadsPage

    /** Kanalın en son videoları — ilk sayfa, tek istek. Akış ekranı bunu kullanır. */
    fun latestUploads(channel: ChannelId, max: Int = 30): List<VideoSummary>

    /** Bir videonun oynatılabilir akışları. */
    fun streams(video: VideoId): VideoStreams

    /** Bir videoyla ilgili videolar. */
    fun related(video: VideoId): List<VideoSummary>

    /** Kanalı handle/URL ile çözer — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun resolveChannel(handleOrUrl: String): ChannelSummary?

    /** Kanalı adla arar — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun searchChannels(query: String): List<ChannelSummary>
}
