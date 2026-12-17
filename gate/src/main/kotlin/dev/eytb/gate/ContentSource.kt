package dev.eytb.gate

import dev.eytb.policy.ChannelId
import dev.eytb.policy.VideoId
import java.time.Instant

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
 * **Bayt aralıkları canlı yayında `null`'dır** (ticket 37): segment tabanlı (OTF/DVR/HLS)
 * akışlarda dosya tek parça değil, numaralı parçalardan oluşur; `init`/`index` diye bir şey
 * yoktur. Aralıkların varlığı bu yüzden DTO'da **açıkça** taşınır ([hasByteRanges]) ve
 * indirme hattı onu sorar. Aralığı olmayan bir akışı `SegmentBase`'li DASH manifestine
 * çevirmek sessizce bozuk bir oynatma üretirdi, o yüzden `:data-extractor` bu durumda
 * `SegmentTemplate` üreticisine (ya da HLS'e) gider.
 *
 * Tek parça (progressive) akışlarda aralıklar **zorunludur**: bir `VideoStreams` nesnesi
 * varsa oynatılabilir demektir; aralıkları olmayan tek parça akış DASH manifestine
 * çevrilemez, yani kaynak hata fırlatır (`DashManifests`).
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
    /**
     * `Initialization@range`: `moov`/`ftyp` başlatma segmenti.
     *
     * `null` = **tek parça değil** (canlı yayın / DVR / OTF): segment tabanlı akış.
     */
    val initRange: ByteRange?,
    /**
     * `SegmentBase@indexRange`: `sidx` kutusu. Segment sınırları buradan okunur.
     *
     * `null` = tek parça değil; bkz. [initRange].
     */
    val indexRange: ByteRange?,
    /** Ses akışları için `false`, video akışları için `true` (YouTube'da muxed akış yok). */
    val isVideoOnly: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val sampleRate: Int = 0,
    val channels: Int = 0,
) {
    /**
     * Bu parça tek parça (bayt aralıklı) bir dosya mı?
     *
     * `false` = segment tabanlı akış (canlı yayın, DVR, OTF). **DVR indirilebilir** (ticket 43):
     * indirme hattı numaralı parçaları `:download/SegmentDownloader` ile sırayla indiriyor.
     * Canlı yayın hâlâ indirilemez (akış biter, yeni parça gelir); OTF'te parça sayısı
     * manifestte yazmıyor → plan kurulamaz. Oynatma yolu bu bayrağı sormaz: manifest/HLS
     * zaten parça listesini taşıyor.
     */
    val hasByteRanges: Boolean get() = initRange != null && indexRange != null
}

/**
 * Bir **altyazı parçası** — oynatıcının videonun yanına eklediği metin izi.
 *
 * Neden `StreamTrack` değil: altyazının bayt aralığı, itag'ı, codec'i yok. Tek bir tam
 * dosya (`timedtext`) ve Media3'ün ayrıştırabileceği bir mime. İkisini tek türde
 * birleştirmek, `initRange`/`indexRange` alanlarını altyazı için yalan hâle getirirdi.
 *
 * **`url` imzalı bir adrestir** ve bu yüzden yalnız kapıdan geçmiş [VideoStreams] içinde
 * doğar; `:app` bu nesneyi hiç görmez (ADR-0001). Seçici, oynatıcının `currentTracks`'inden
 * yalnız dil/etiket okur.
 *
 * **`id` extractor'ın kimliği DEĞİL.** Extractor'ın `SubtitlesStream.getId()`'i
 * `dil + "." + biçim` (`SubtitlesStream.java:239-241`), yani iki İngilizce parça (`en`,
 * `en-CC1`) aynı kimliği alır. Çakışan kimlik seçicide ayırt edilemez, o yüzden kimlik
 * dil + etiket + üretim türünden kurulur (`:data-extractor/Subtitles.kt`).
 */
data class SubtitleTrack(
    /** Benzersiz kimlik: `dil|etiket|auto|authored` (bkz. sınıf KDoc'u). */
    val id: String,
    /** İmzalı `timedtext` adresi. */
    val url: String,
    /** Media3'ün ayrıştırıcısının tanıdığı mime (`application/ttml+xml`, `text/vtt`). */
    val mimeType: String,
    /** `en`, `tr`, `tr-TR`… — seçicinin dil eşleştirmesi buna dayanır. */
    val languageTag: String,
    /** Parçanın adı; kaynak ad vermezse dil adı. Boş bırakılmaz. */
    val label: String,
    /** YouTube'un otomatik ürettiği (ASR) parça mı? Seçicide işaretlenir. */
    val isAutoGenerated: Boolean,
) {
    companion object {
        /**
         * Oynatıcının **gerçekten** ayrıştırabildiği altyazı mime'ları. Tek kaynak: eşleme
         * (`:data-extractor/Subtitles.kt`), canary ve testler buraya bakar.
         *
         * Media3 1.11.1'in `DefaultSubtitleParserFactory`'si bu iki mime'ı tanır. Tanımadığı
         * bir mime **sessiz** "altyazı yok" demektir (yan metin kaynağı yükleme hatasını akış
         * sonu sayıyor), o yüzden beyaz liste kapının sözleşmesi: yeni bir biçim eklemek için
         * önce Media3'ün ayrıştırıcısı doğrulanmalı.
         */
        val SUPPORTED_MIME_TYPES: Set<String> = setOf(MIME_TTML, MIME_VTT)

        const val MIME_TTML: String = "application/ttml+xml"
        const val MIME_VTT: String = "text/vtt"
    }
}

/**
 * Bir **kalite seçeneği** — oynatıcının "Kalite" menüsündeki tek satır.
 *
 * ## Neden URL değil, **kimlik**
 *
 * Bu tür bir *teklif*tir, bir *izin* değil (ADR-0001). Menüde görünmesi hiçbir şeyi
 * oynatılabilir yapmaz: seçilen kimlik `streams(video, option)`'a geri verilir ve kapı o
 * çağrıda **yeniden** karar verir. Adres taşısaydı liste, kapının dışında dolaşan bir
 * yetenek belgesi olurdu.
 *
 * ## Neden yükseklik başına **tek** satır
 *
 * Kullanıcı kodek seçmez; kodek tercihi (AV1 → VP9 → H.264) `:data-extractor`'daki
 * `TrackSelector`'ın işi.
 * Aynı yükseklikte iki kodek iki satır olsaydı çocuğa anlamı olmayan bir seçim
 * sorulurdu. Bu yüzden aynı yükseklikten **tek** aday listelenir ve `id` o adayın
 * kimliğidir.
 *
 * Kaynak, NewPipe'ın `ListHelper.getSortedStreamVideosList`'i ile aynı sırayı izler:
 * çözünürlük **azalan** (720p üstte, 144p altta).
 */
data class VideoOption(
    /** Kararlı kimlik — `video-<itag>`. Extractor'ın itag'ı temsil başına sabittir. */
    val id: String,
    /** Piksel yüksekliği (`720`). Menüde `"720p"` diye yazılır. */
    val height: Int,
    /** Kodek ailesi: `av01`, `vp9`, `avc1`. Kullanıcıya **gösterilmez** (seçim verisi). */
    val codec: String,
    /** Tepe bit hızı (bit/s) — aynı yükseklikteki adaylar arasında son belirleyici. */
    val bitrate: Int,
    /**
     * Kare/sn (`60`, `30`…); bilinmiyorsa `0`. Aynı yükseklik + aynı kodek ailesi iki satır
     * olursa menü etiketini ayırmak için kullanılır (`720p VP9 60fps` / `720p VP9 30fps`).
     * Varsayılan `0`: alanı doldurmayan eski kaynaklar/testler etiketlerini değiştirmez.
     */
    val fps: Int = 0,
) {
    companion object {
        /**
         * `itag` → seçenek kimliği. Tek kaynak: `:data-extractor` üretirken, `:playback`
         * seçerken ve testler buraya bakar. `itag` temsil başına sabit olduğu için kimlik
         * iki ayrı extraction'da aynı çıkar — yeniden hazırlama bunu varsayıyor.
         */
        fun idOf(itag: Int): String = "video-$itag"

        /**
         * **Otomatik (ABR)** seçenek kimliği: HLS master playlist sunulur, Media3 bant
         * genişliğine göre varyant seçer; tavan [VideoStreams.hlsMaxHeight] ile master
         * filtrelenerek uygulanır (ADR-0026).
         */
        const val AUTO_ID: String = "video-auto"

        /**
         * **SABR'siz seçim** kimliği — yalnız `:playback` kullanır: SABR yolu oynatma anında
         * reddedilirse (sunucu medya vermiyor) servis aynı videoyu bu kimlikle yeniden çözer
         * ve kaynak SABR dışı en iyi adayı (HLS/doğrudan) seçer. Menüde **görünmez**:
         * [VideoStreams.videoOptions] listesine girmez. Tanınmayan kimlik gibi yok sayılmaz;
         * kaynağın bu kimlik için ayrı dalı vardır. Karar değildir: seçim yine kapıdan geçer.
         */
        const val NO_SABR_ID: String = "video-no-sabr"

        /**
         * **Hızlı başlangıç** kimliği (2026-12-17) — yalnız `:playback`/`NewPipeContentSource`
         * kullanır: "Önce hızlı aç" ayarı açıkken video önce **en hızlı açılan** seçimle
         * başlar (donanım kod çözücülü H.264, sınır içinde küçük çözünürlük; yedek yolda
         * token istemeyen HLS/doğrudan AVC1), tercih edilen kodek (AV1 → VP9 → H.264) arka
         * planda çözülüp oynatma başlayınca aynı konumdan devralır. Menüde **görünmez**.
         */
        const val FAST_START_ID: String = "video-fast-start"

        /**
         * [ContentSource.noteStreamFailure] yolu adı: SABR okuyucusunun reddi (`sabr: no media`).
         * Tek kaynak — `:playback` bildirir, `:data-extractor` hatırlar; iki modül de buraya bakar.
         */
        const val SABR_FAILURE_PATH: String = "sabr"
    }
}

/**
 * **SABR (UMP) akışı** — `web_embedded` yedeğinin tokens-free adaptif VP9/Opus biçimleri.
 *
 * Kanal allowlist'inde olan bir videonun `streams()` çağrısında `web_embedded` yanıtından
 * doğar; `:gate` yalnız saf veri taşır (adres imzalıdır, loglanmaz). Oynatıcı katmanı
 * bayt akışını `SabrDataSource` ile ister; istek başına `StreamerContext` istemci kimliği
 * (client 56) ve `videoPlaybackUstreamerConfig` zorunludur.
 *
 * `poToken` WebPO (BotGuard) streaming tokenidir (base64url, visitorData'ya bağlı) ve
 * `StreamerContext` alan 2'ye ham bayt olarak gider. `null` ise tokens-free SABR yalnız
 * ilk 60 saniyede çalışır; 60 s'de sunucu `StreamProtectionStatus=3` (attestation required)
 * döndürür ve akış durur.
 */
data class SabrStreams(
    /** `n` (nsig) değeri çözülmüş `serverAbrStreamingUrl`. Ham değerle googlevideo 403 döner. */
    val url: String,
    /** `videoPlaybackUstreamerConfig` baytları, Base64 (URL-safe, dolgusuz olabilir). */
    val ustreamerConfigB64: String,
    /** `web_embedded` istemci sürümü (`StreamerContext.clientInfo.clientVersion`). */
    val clientVersion: String,
    val videoItag: Int,
    val audioItag: Int,
    /** Kapsayıcı mime (`video/webm`, `audio/webm`); codecs ayrı alanda. */
    val videoMime: String,
    val audioMime: String,
    val videoHeight: Int,
    /** Video kodek dizgisi (ör. `vp09.00.21.08.01.05.01.06.00`). */
    val videoCodec: String,
    val poToken: String? = null,
    val videoWidth: Int = 0,
    val videoBitrate: Int = 0,
    val videoFps: Int = 0,
    val audioCodec: String = "",
    val audioBitrate: Int = 0,
    val audioSampleRate: Int = 0,
    val audioChannels: Int = 0,
    /** SABR POST'larında kullanılacak User-Agent (gömme istemcinin Safari UA'sı). */
    val userAgent: String = "",
    /** Gömme yanıtının `visitorData`'sı — PO-token tedarikçisine ve oturum bağlamına taşınır. */
    val visitorData: String? = null,
)

/** Ses izinin türü — YouTube `audioTrack` / DASH `Role` karşılığı (özgün, dublaj, betimleme…). */
enum class AudioKind {
    ORIGINAL,
    DUBBED,
    DESCRIPTIVE,
    SECONDARY,
    UNKNOWN,
}

/**
 * **Seçilebilir bir ses izi** (özgün dil / dublaj) — 2026-12-16.
 *
 * Extractor dublajlı videoda her dil için ayrı ses akışları verir (`audioTrackId` "tr.3",
 * tür ORIGINAL/DUBBED…). Her iz oynatıcıya **kendi tek-`Representation`'lı DASH manifestiyle**
 * taşınır; `:playback` hepsini birleştirir, seçim Media3 `Tracks` üzerinden ayarlarda yapılır.
 *
 * Adres taşır → yalnız `:playback` (kapıdan geçmiş `VideoStreams` içinde) görür; `:app`
 * görmez (ADR-0001). İndirme varsayılan (özgün) sesi kullanır; bu liste yalnız oynatma içindir.
 */
data class AudioTrackStreams(
    val track: StreamTrack,
    val dashManifest: String,
    /** BCP-47 dil kodu (`tr`, `en`, `zh-Hans`); bilinmiyorsa `null`. */
    val language: String? = null,
    /** YouTube'un verdiği ad (`Turkish`, `English original`); bilinmiyorsa `null`. */
    val name: String? = null,
    val kind: AudioKind = AudioKind.UNKNOWN,
    /** YouTube `audioTrackId` (`tr.3`) — gruplama/teşhis; adres değil. */
    val audioTrackId: String? = null,
    /** Otomatik dublaj (`isAutoDubbed`) mi? */
    val isAutoDubbed: Boolean = false,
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
    /**
     * **Ses izleri** (dublaj seçimi): özgün + dublajlar, varsayılan (özgün) iz ilk sırada.
     * Boş = tek ses izi (`audio`/`audioDashManifest` yeterlidir) — dublajsız video, HLS,
     * SABR, canlı. Doluysa her izin kendi manifesti vardır ve `:playback` videoyu hepsiyle
     * birleştirir; seçim oynatıcı ayarlarındaki "Dublaj" sayfasında yapılır.
     */
    val audioTracks: List<AudioTrackStreams> = emptyList(),
    val videoDashManifest: String,
    /**
     * Altyazı parçaları. **Boş liste normaldir** — her videoda altyazı yok.
     *
     * Ayrıca altyazı videonun **parçası** değil **eki**dir: bu liste boş olduğunda da
     * oynatma tamdır. Varsayılan değerin `emptyList()` olması bilinçlidir, `null` değil:
     * "altyazı yok" ile "altyazı bilinmiyor" arasında bir ayrım oynatıcıya yaramaz.
     */
    val subtitles: List<SubtitleTrack> = emptyList(),
    /**
     * Bu video için **sunulan** kalite seçenekleri (çözünürlük azalan).
     *
     * `video` her zaman bunlardan **biri**dir; `selectedVideoOption` hangisi olduğunu söyler.
     * Liste bir izin değildir (bkz. [VideoOption]): seçim yapıldığında kapı yeniden karar
     * verir. Boş liste "kaynak seçenek sunmuyor" demektir ve oynatıcı menüsü tek satıra düşer.
     */
    val videoOptions: List<VideoOption> = emptyList(),
    /** [videoOptions] içinden **seçilmiş** olanın kimliği; `null` = bilinmiyor. */
    val selectedVideoOption: String? = null,
    /**
     * İndirme popup'ının **sunulan seçenekleri** (ticket 33): çözünürlük × kodek + yalnız ses.
     *
     * [videoOptions] ile aynı sözleşme: **kimlik** taşır, adres taşımaz ([DownloadOption]).
     * Seçilen kimlik indirme başlarken [ContentSource.streams]'e geri verilir ve kapı
     * yeniden karar verir — liste bir izin belgesi değildir. Boş liste "indirilebilir seçenek
     * yok" demektir (canlı yayın); oynatma menüsünü etkilemez.
     */
    val downloadOptions: List<DownloadOption> = emptyList(),
    /**
     * **Canlı yayın mı** (ticket 37)? `false` = kayıt (VOD), DVR ya da bitmiş yayın.
     *
     * Ayrım ürün davranışını belirliyor ve GLOSSARY'deki tanıma birebir uyar:
     * **canlı** → seek yok, hız yok, indirme yok, `CANLI` rozeti; **DVR** (yayın bittikten
     * sonraki kayıt) → canlı değildir, seek ve indirme normal kurallara döner.
     *
     * Yalnız bir **kimlik** taşır; adres değil. Adres gibi davranmaması bilinçli: bu bayrak
     * kapıdan geçmiş bir [VideoStreams] içinde doğuyor, dolayısıyla kararı vermiyor,
     * kararın sonucunu anlatıyor.
     */
    val isLive: Boolean = false,

    /**
     * **Yayını bitmiş** canlı yayının DVR kaydı (ticket 43).
     *
     * Canlı **değildir** (GLOSSARY: DVR) ve ayrı bir bayrak olmasının tek sebebi indirme
     * yolu: DVR parçaları numaralıdır (`&sq=N`), yani `StreamTrack.initRange`/`indexRange`
     * **yoktur** ve `hasByteRanges` `false` döner. Buna rağmen indirilebilir — `:download`
     * parça planını manifestin `SegmentTemplate`'ından kurar (`SegmentPlan`).
     *
     * Varsayılanı `false`: bayrağı taşımayan kaynaklar (yerel indeks, testler) indirme
     * yolunu değiştirmez. Ters varsayılan, bayt aralığı olmayan her akışı (OTF dahil)
     * "indirilebilir" ilan ederdi.
     */
    val isDvr: Boolean = false,
    /**
     * Canlı yayının **HLS** manifesti (`StreamInfo.getHlsUrl()`), varsa.
     *
     * Neden DASH değil: ölçüldü (ticket 37, 2026-12-13) — extractor'ın iki DASH üreticisi de
     * yayının **ilk** parçasını (`sq=0`) istiyor; saatlerdir açık bir canlı yayında o parça
     * artık sunulmuyor (HTTP 404) ve üretici manifest üretemiyor. HLS manifestini ise
     * YouTube doğrudan veriyor ve Media3 onu **canlı** olarak (kayan pencere, canlı uçtan
     * devam) oynatıyor. Yani canlı yayında kullanılan yol, extractor'ın verdiği manifesttir —
     * elle canlı altyapı yok.
     *
     * `null` = kaynak HLS sunmadı (canlı olmayan her şey, ve HLS'siz canlı).
     */
    val liveHlsUrl: String? = null,
    /**
     * **Tek dosyalık (muxed) progressive akış** — `web_embedded` yedeğinden.
     *
     * Extractor'ın asıl istemcisi (VisionOS) YouTube'un "oturum doğrulaması" (LOGIN_REQUIRED)
     * kapısına takıldığında `:data-extractor` gömme oynatıcı istemcisiyle (WEB_EMBEDDED_PLAYER)
     * akışı alır; bu istemcinin verdiği tek URL'li format (itag 18, 360p, ses+görüntü birlikte)
     * `n` (nsig) parametresi çözüldükten sonra buraya konur. Doluysa oynatma **tek
     * `ProgressiveMediaSource`** ile gider (`PRORESSIVE_SINGLE`): kalite seçenekleri, altyazı ve
     * indirme **sunulmaz** (boş liste), süre/başlık/kimlik `videoDetails`'ten gelir.
     */
    val progressiveUrl: String? = null,
    /**
     * **Kayıt (VOD) HLS manifesti** — `web_embedded` yedeğinden (seçilen **tek varyantın**
     * playlist adresi, `n` değerleri çözülmüş).
     *
     * Yedekte master manifesti varyantlara ayrılır (144p…1080p, hepsi `avc1`); kalite menüsü
     * bu varyantlardan kurulur ve secim `streams(video, option)` ile geri gelir (normal
     * yoldaki DASH temsili seçimiyle aynı sözleşme). Doluysa oynatma HLS yolundan
     * (`HLS_VOD`) gider; `progressiveUrl` yalnız HLS yoksa kullanılır. Altyazı ve indirme bu
     * yolda **sunulmaz** (boş liste).
     */
    val hlsUrl: String? = null,
    /**
     * [hlsUrl] yolunun `n` (nsig) eşlemesi: `ham → çözülmüş`.
     *
     * Playlist **metni** ve parça adresleri oynatma sırasında okunurken bu eşlemeyle
     * değiştirilir (`:playback/NsigRewriteDataSource`): varyant playlist'inin içindeki
     * segment URL'leri ham `n` taşır, segmentler de 403 istemez. Boş eşleme = değişiklik yok.
     */
    val hlsNsig: Map<String, String> = emptyMap(),
    /**
     * Hazırlıkta `completeNsig` için bir kez indirilen varyant playlist metinleri:
     * anahtar **nihai** (n çözülmüş) playlist adresi, değer ham yanıt gövdesi.
     *
     * ExoPlayer varyant playlist'ini ikinci kez ağdan çekmesin diye `:playback`
     * (`NsigRewriteDataSource`) bu metni bir kez kullanır: `maxHeight` süzme ve
     * `NsigUrls.rewritePlaylist` ağ yanıtındaki gibi uygulanır. Girdi tükenince
     * (bir sonraki açılış) normal upstream yolu çalışır. Boş = prefetch yok.
     */
    val hlsPrefetchedPlaylists: Map<String, String> = emptyMap(),
    /**
     * Otomatik (ABR) HLS'te üst sınır (piksel yüksekliği): master playlist bu yükseklikten
     * yüksek `RESOLUTION` satırlarından arındırılır (veri tasarrufu 480p tavanı dahil).
     * `null` = süzme yok. Yalnız `AUTO_ID` seçildiğinde doludur (ADR-0026).
     */
    val hlsMaxHeight: Int? = null,
    /**
     * **SABR (UMP) adaptif akışı** — `web_embedded` yedeğinden seçilen VP9/Opus çifti.
     *
     * Doluysa oynatma `SABR_VOD` yolundan gider: video ve ses ayrı `ProgressiveMediaSource`
     * olarak `SabrDataSource` (UMP POST) ile okunur ve `MergingMediaSource` ile birleşir.
     * `null` = normal yol (DASH/HLS/progressive). Varsayılan `null`: bu alanı taşımayan
     * kaynaklar ve testler değişmez.
     */
    val sabr: SabrStreams? = null,
) {
    /**
     * İndirme sunulabilir mi? Canlı yayın **hayır** (ticket 37): akış bitmez, numaralı
     * parçalardan oluşur ve düğme sunulup hata vermek yasak.
     *
     * **DVR evet** (ticket 43), **kodek ayrımı olmadan**: indirme bir iz demetidir
     * (ADR-0010), yani iki iz ayrı dosyaya yazılıp oynatmada birleştiriliyor. Mux hattı
     * kalktığı için "mux'lanabilir çift" kısıtı da kalktı: YouTube DVR kayıtları VP9/Opus
     * (webm) geliyor ve bu çift artık **indirilebilir** — konteyner/kodek seçimi indirme
     * kararını etkilemiyor.
     *
     * Kalan tek ayrım **canlı** (bitmemiş): `sq` numaraları sabit değil, indirilecek dosya
     * yok. Düğme çizilmiyor, `DownloadSpec` de ikinci savunma olarak reddediyor.
     */
    val downloadable: Boolean
        get() = !isLive &&
            (
                (audio.hasByteRanges && video.hasByteRanges) ||
                    (isDvr && !audio.hasByteRanges && !video.hasByteRanges)
                )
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
    /**
     * Yayın tarihi — **`null` = kaynak tarih vermedi.**
     *
     * Tarih burada bir *gösterim* alanı değil, **veri**: akış sıralaması (ticket 13) ve
     * kanal satırındaki "2 gün önce" (ticket 19) buna dayanıyor. `:app` extractor'ı
     * görmediği için alan kapının DTO'sunda durmak zorunda.
     *
     * **Uydurma tarih yazılmaz.** Kaynak tarih vermezse (canlı yayın, ayrıştırılamayan
     * metin) `null` kalır ve gösterimde o alan **hiç** yazılmaz — "bilinmiyor" gibi bir
     * metin de yazılmaz. Ayrıştırma başarısız olduğunda bir tahmin üretmek, sıralamayı
     * ve "yeni videolar" iddiasını sessizce yanlış yapar.
     *
     * Alan sona `null` varsayılanıyla eklendi: mevcut çağrı yerleri kırılmaz.
     */
    val uploadedAt: Instant? = null,
    /**
     * **Canlı yayın mı** (ticket 37)? Yalnızca satırda `CANLI` rozeti çizmek ve canlı bir
     * satıra **indirme eylemi sunmamak** için. Oynatma kararı bu bayrağa dayanmaz: o karar
     * oynatma anında [VideoStreams.isLive]'a ve kapıya bakar (ADR-0001).
     *
     * Varsayılanı `false` bilinçli: bayrağı taşımayan kaynaklar (yerel indeks satırları,
     * testler) "canlı değil"e düşer, yani dar bir varsayılan. Ters varsayılan, canlı olmayan
     * her videoyu rozetli gösterirdi.
     */
    val isLive: Boolean = false,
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

    /**
     * Bir videonun oynatılabilir akışları.
     *
     * @param option bir **kimlik**: [videoOptions]'tan `video-137` ya da [downloadOptions]'tan
     *   `audio-140` (yalnız ses, ticket 33). `null` = kaynağın kendi seçimi (kodek tercihi +
     *   çözünürlük sınırı). Tanınmayan bir kimlik **hata değildir**: kaynak kendi seçimine
     *   döner — kimlik bir izin değil, bir tercihtir. Bu yüzden uydurma bir kimlik göndermek
     *   kapıyı açmaz, yalnız yok sayılır.
     */
    fun streams(video: VideoId, option: String? = null): VideoStreams

    /**
     * Oynatıcı bu videonun akışında bir **kaynak hatası** gördü; kaynak bunu bir sonraki
     * [streams] çağrısında hesaba katabilir. Neden var: bazı videolarda SABR sunucusu hiç
     * medya vermiyor (2026-12-16 ölçümü: 22/22 itag reddedildi). Oynatıcı videoyu
     * [VideoOption.NO_SABR_ID] ile yeniden çözer; kaynak da aynı hatayı bir daha
     * yaşatmamak için reddi kısa süre hatırlar (o videoda SABR satırı sunulmaz, token
     * üretilmez).
     *
     * Varsayılan no-op: kaynağı olmayan test sahteleri için. **Yetki vermez/almaz**:
     * allowlist, bütçe ve pencere kararına dokunmaz; yalnız kaynağın kendi tercihini eğler.
     *
     * @param path hangi yol reddedildi (`"sabr"` — SABR okuyucusunun `sabr: …` hatası).
     */
    fun noteStreamFailure(video: VideoId, path: String) {}

    /**
     * Videonun **sunulan** kalite seçenekleri (çözünürlük azalan, yükseklik başına tek satır).
     *
     * Neden ayrı metot: menü açılmadan önce liste gerekebilir ve o çağrı bir MPD üretmek
     * zorunda değil. **Yetki vermez**: listede görünmek oynatma izni değildir (ADR-0001);
     * seçim [streams] üzerinden geri döner.
     *
     * Varsayılan boş liste: kaynağı olmayan (test sahteleri) uygulamalar tek satırlı menüye
     * düşer, yani bu metodu uygulamamak sessiz bir yanlış değil, dar bir varsayılandır.
     */
    fun videoOptions(video: VideoId): List<VideoOption> = emptyList()

    /**
     * İndirme popup'ının seçenek listesi (ticket 33) — **kapıdan** ([GatedContentSource]).
     *
     * Ayrı metot olmasının sebebi [videoOptions] ile aynı: popup açılmadan önce liste
     * gerekir ve o çağrı bir indirme planı kurmak zorunda değil. **Yetki vermez**: listede
     * görünmek indirme izni değildir; seçim [streams]'e kimlik olarak döner ve kapı o
     * çağrıda yeniden karar verir (ADR-0001).
     *
     * Varsayılan boş liste: kaynak seçenek bildirmeyen (test sahteleri, yerel indeks)
     * uygulamalar popup'ta "seçenek yok" gösterir — dar varsayılan, sessiz yanlış değil.
     */
    fun downloadOptions(video: VideoId): List<DownloadOption> = emptyList()

    /** Bir videoyla ilgili videolar. */
    fun related(video: VideoId): List<VideoSummary>

    /**
     * Kanalın **şu an canlı** yayınları (ticket 37, "Canlı" sekmesi).
     *
     * Yalnız gerçekten canlı olanlar döner: "yayın planlandı" (upcoming) satırları buraya
     * **girmez** — açıldığında oynatılabilir bir akış yok ve listede göstermek "yayın var"
     * demek olurdu. Allowlist dışı kanal için kaynak **hiç çağrılmaz** ([GatedContentSource]).
     *
     * Varsayılan boş liste: kaynak canlı sekmesini desteklemiyorsa yüzey "canlı yayın yok"
     * der; uydurma satır üretmez.
     */
    fun channelLive(channel: ChannelId): List<VideoSummary> = emptyList()

    /**
     * Kanalın **kendi** oynatma listeleri (ticket 36, "Oynatma listeleri" sekmesi).
     *
     * Liste bir **düzen**dir, izin değil (ADR-0007): burada dönen kimlikler yalnız bir
     * listeyi *açar*; içindeki videolar [playlistItems] ile gelir ve her oynatma yine
     * kapıdan geçer. Bu yüzden dönen tür adres değil **kimlik** taşır.
     *
     * Allowlist dışı kanal için kaynak **hiç çağrılmaz** ([GatedContentSource]).
     */
    fun channelPlaylists(channel: ChannelId): List<ChannelPlaylist> = emptyList()

    /**
     * Bir listedeki videolar — ilk sayfa.
     *
     * Kapı bu listeyi **kanal bazında** süzer: allowlist'te olmayan kanalın videosu
     * sessizce **düşer** (satır olarak bile görünmez, "kullanılamıyor" yazılmaz — ADR-0007).
     * Süzgeç bir gizleme değil, veri filtresidir: düşen öğenin kimliği arayüze hiç gitmez.
     */
    fun playlistItems(playlistId: String): List<VideoSummary> = emptyList()

    /**
     * Kanalın **Hakkında** sekmesi için künyesi: ad + açıklama (ticket 36).
     *
     * Neden ayrı metot: [channelUploads] kanal yanıtını okuyup **atıyor** (açıklama o
     * yanıtta var ama `ContentSource`'un akış sözleşmesinde yeri yok). Hakkında sekmesi
     * tembel açıldığı için bu, sayfa açılışına ek bir istek getirmiyor.
     *
     * **İçerik taşımaz**: yalnız ad ve açıklama. Bağlantılar da taşınmaz — çocuk
     * uygulamasından dışarı çıkış yolu yok (ADR-0001).
     */
    fun channelDetails(channel: ChannelId): ChannelDetails? = null

    /** Kanalı handle/URL ile çözer — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun resolveChannel(handleOrUrl: String): ChannelSummary?

    /** Kanalı adla arar — **ebeveyn modu**: kanal allowlist'e eklemek için. */
    fun searchChannels(query: String): List<ChannelSummary>
}
