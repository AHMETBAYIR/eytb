package dev.eytb.canary

import dev.eytb.data.DashManifestAudit
import dev.eytb.data.NewPipeContentSource
import dev.eytb.data.SabrAbrRequest
import dev.eytb.data.SabrClient
import dev.eytb.data.StreamProtectionStatus
import java.util.Base64
import dev.eytb.data.RssChannelFeed
import dev.eytb.gate.ContentDenied
import dev.eytb.gate.GatedContentSource
import dev.eytb.gate.NsigUrls
import dev.eytb.gate.StreamDurations
import dev.eytb.gate.SubtitleTrack
import dev.eytb.gate.VideoStreams
import dev.eytb.policy.AllowList
import dev.eytb.policy.BudgetLedger
import dev.eytb.policy.ChannelId
import dev.eytb.policy.Minutes
import dev.eytb.policy.Profile
import dev.eytb.policy.ProfileId
import dev.eytb.policy.TimeOfDay
import dev.eytb.policy.Window
import dev.eytb.policy.PolicyEngine
import dev.eytb.policy.Schedule
import dev.eytb.policy.TrustedClock
import dev.eytb.policy.VideoId
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

/**
 * Günlük entegrasyon canary'si.
 *
 * Ham extractor'ı değil, **ürünün gerçek yolunu** test eder: `GatedContentSource` →
 * `NewPipeContentSource` → extractor. Böylece extractor kırılması kadar, kapının
 * kendisi veya arayüz uyumsuzluğu da yakalanır.
 *
 * Denetledikleri:
 * 1. Kanal çözme (`@handle` → `UC…`)
 * 2. Allowlist'teki kanalın videosu için **oynatılabilir adres** (gerçekten bayt döner)
 * 3. Oynatılabilir **DASH manifesti**: ses ve video için üretilen MPD ayrıştırılıyor,
 *    `SegmentBase`/`Initialization` aralıkları DTO ile karşılaştırılıyor ve Media3'ün
 *    yürüyeceği yol (sidx → init → ilk medya segmenti) gerçek Range istekleriyle yürünüyor
 *    (`DashManifestProbe`)
 * 4. Allowlist dışı kanalın videosu için **ret** — kapı gerçek yolda çalışıyor mu
 * 5. **Reklamsızlık** (ticket 25): üretilen MPD'lerde tek `Period`/`Representation`, tüm
 *    mutlak adresler `*.googlevideo.com` ve seçilen akışların süresi videonun süresine eşit
 *    — akışa reklam eklenmiş olsa süre uzardı (`verifyNoAds`)
 * 6. Kanal akışı (imleç sayfalaması)
 *
 * Herhangi bir adım başarısız olursa istisna fırlar, süreç sıfır olmayan kodla çıkar.
 * Kanıt: `docs/research/extractor-spike.md`, `docs/research/ticket-05-channels.md`.
 */
internal object CanaryCheck {

    /** "Me at the zoo" — YouTube'un ilk yüklemesi (2005). Silinmesi/privatlanması neredeyse imkânsız. */
    const val SUBJECT_VIDEO_ID = "jNQXAC9IVRw"
    private const val SUBJECT_TITLE = "Me at the zoo"
    private const val SUBJECT_CHANNEL_HANDLE = "@jawed"

    /** Başka bir kanalın videosu: kapının **ret** vereceğini kanıtlamak için. */
    const val OTHER_CHANNEL_VIDEO_ID = "aqz-KE-bpKQ"

    /**
     * **Sayfalama probu** (ticket 29): 30'dan fazla video döndüren bir kanal.
     *
     * `jawed` tek videoludur, yani ikinci sayfa diye bir şey yok — sayfalama onarımının
     * geri gelip gelmediğini yalnız bu kanal gösterebilir. Ölçüm (ticket 29): 4 sayfa,
     * her sayfa 30 öğe.
     */
    private const val PAGED_CHANNEL_HANDLE = "@kurzgesagt"

    /**
     * **web_embedded yedeği** için gerçek "oturum kapısı" videosu (ADR-0015, ölçüm 2026-12-15):
     * Murat Özdemir kanalı — extractor'ın VisionOS istemcisi LOGIN_REQUIRED döndürür, gömme
     * oynatıcı istemcisi HLS verir. Canary bu yolu (WebEmbeddedPlayer + n-sig çözümü + HLS
     * segmenti) her gün gerçek ağa karşı yürütür; bozulursa kırmızı olur.
     */
    const val GATED_VIDEO_ID = "j6F-bXTR2K0"
    private const val GATED_CHANNEL_ID = "UCLVKHszr1tVpK-lZdQrWjEw"

    private const val PROBE_BYTES = 2048

    fun run(): String {
        val fetcher = JvmHttpFetcher()
        val source = NewPipeContentSource(fetcher)

        // 1) Kanal çözme
        val jawed = source.resolveChannel(SUBJECT_CHANNEL_HANDLE)
            ?: throw IllegalStateException("$SUBJECT_CHANNEL_HANDLE çözülemedi")
        check(jawed.channelId.value.startsWith("UC")) {
            "kanal kimliği UC… değil: ${jawed.channelId.value}"
        }

        // Kapı: yalnızca jawed'ın kanalı izinli, her gün açık bir pencere, bol bütçe.
        // `PolicyEngine` artık tek tek ayar değil **profil** alıyor (ticket 23); canary da
        // ürünün gerçek yolundan geçmeli, o yüzden bir profil kuruluyor.
        val engine = PolicyEngine(
            profile = Profile(
                id = ProfileId.DEFAULT,
                name = "Canary",
                position = 0,
                allowList = AllowList(setOf(jawed.channelId)),
                budget = Minutes(600),
                window = Window(TimeOfDay(0, 0), TimeOfDay(23, 59)),
            ),
            ledger = BudgetLedger(),
            clock = TrustedClock.fresh(
                zone = java.time.ZoneId.of("UTC"),
                wallNow = { java.time.Instant.now() },
                // JVM: canary için doğru; Android'de SystemClock.elapsedRealtime() verilir.
                elapsedNow = { Duration.ofNanos(System.nanoTime()) },
            ),
        )
        val gated = GatedContentSource(source, engine)

        // 2) İzinli video: oynatılabilir adres + gerçekten bayt
        val streams = gated.streams(VideoId(SUBJECT_VIDEO_ID))
        check(streams.title == SUBJECT_TITLE) { "başlık beklenenden farklı: ${streams.title}" }
        check(!streams.audioUrl.contains("pot=")) { "ses URL'inde pot= var; PO token gerekiyor olabilir" }
        val audioProbe = probe(streams.audioUrl)
        val videoProbe = probe(streams.videoUrl)

        // 2b) Oynatmanın ön koşulu: Media3'ün tüketebileceği manifest.
        // Yalnızca "MPD boş değil" demiyoruz: manifesti ayrıştırıp Media3'ün yürüyeceği
        // yolu (sidx → init → ilk segment) kendimiz yürüyoruz.
        val audioManifest =
            DashManifestProbe.verify("audio", streams.audioDashManifest, streams.audio)
        val videoManifest =
            DashManifestProbe.verify("video", streams.videoDashManifest, streams.video)

        // 2c) Altyazı: yapısal doğrulama + gerçek gövde probe'u.
        // **Uydurma beklenti yok**: "Me at the zoo" altyazısız olabilir; liste boşsa patlamaz,
        // `subtitles=none` yazar. Boşken patlamak canary'yi yalancı yapardı.
        val subtitleReport = verifySubtitles(streams.subtitles)

        // 2d) **Reklamsızlık** (ticket 25): yapı + host + süre iddiası.
        val noAdsReport = verifyNoAds(streams)

        // 3) Allowlist dışı kanal: kapı gerçek yolda ret veriyor mu
        val denied = runCatching { gated.streams(VideoId(OTHER_CHANNEL_VIDEO_ID)) }
        check(denied.exceptionOrNull() is ContentDenied) {
            "allowlist dışı video reddedilmedi: ${denied.exceptionOrNull() ?: "izin verildi"}"
        }

        // 4) Kanal akışı ve imleç
        val page = gated.channelUploads(jawed.channelId)
        check(page.items.isNotEmpty()) { "kanal akışı boş" }

        // 5) **Sayfalama probu** (ticket 29): 2. sayfa gerçekten çekilebiliyor mu?
        // Onarımın geri gelmemesi için kalıcı: ikinci sayfa `ParsingException: URL not accepted`
        // ile düşerse canary kırmızı olur, release durur.
        val paged = source.resolveChannel(PAGED_CHANNEL_HANDLE)
            ?: throw IllegalStateException("$PAGED_CHANNEL_HANDLE çözülemedi")
        val pagedAllow = AllowList(setOf(paged.channelId))
        val pagedGated = GatedContentSource(
            source,
            PolicyEngine(
                profile = Profile(
                    id = ProfileId.DEFAULT,
                    name = "Canary",
                    position = 0,
                    allowList = pagedAllow,
                    budget = Minutes(600),
                    window = Window(TimeOfDay(0, 0), TimeOfDay(23, 59)),
                ),
                ledger = BudgetLedger(),
                clock = TrustedClock.fresh(
                    zone = java.time.ZoneId.of("UTC"),
                    wallNow = { java.time.Instant.now() },
                    elapsedNow = { Duration.ofNanos(System.nanoTime()) },
                ),
            ),
        )
        val page1 = pagedGated.channelUploads(paged.channelId, cursor = null)
        check(page1.items.size >= 30) {
            "sayfalama probu için kanal çok küçük: ${page1.items.size} öğe (${paged.channelId.value})"
        }
        val firstCursor = page1.next
            ?: throw IllegalStateException("ilk sayfa `next = null` dedi: tek sayfada bitti sanılıyor")
        val page2 = pagedGated.channelUploads(paged.channelId, cursor = firstCursor)
        check(page2.items.isNotEmpty()) { "ikinci sayfa boş" }
        val overlap = page1.items.map { it.videoId.value }.intersect(
            page2.items.map { it.videoId.value }.toSet(),
        )
        check(overlap.isEmpty()) { "sayfalar çakışıyor (imleç ilerlemiyor): $overlap" }

        // 6) **RSS tazelik yolu** (ticket 29): tek istek, extractor yok.
        val feed = RssChannelFeed(fetcher).feed(jawed.channelId)
            ?: throw IllegalStateException("RSS akışı okunamadı: ${jawed.channelId.value}")
        check(feed.videos.any { it.videoId == SUBJECT_VIDEO_ID }) {
            "RSS akışında ${SUBJECT_VIDEO_ID} yok: ${feed.videos.map { it.videoId }}"
        }

        // 7) **web_embedded yedeği** (ADR-0015): YouTube'un "oturum doğrulaması" istediği
        //    video. Ürün yolu: NewPipeContentSource (VisionOS → LOGIN_REQUIRED → yedek) +
        //    n-sig çözümü (node'da yt-dlp-ejs) + HLS varyantı. Sonra varyant playlist'i ve
        //    ilk segmenti **çözülmüş n / hlsNsig** ile gerçekten bayt döndürmeli (ham n 403).
        val fallbackSource = NewPipeContentSource(fetcher, jsEvaluator = NodeJsEvaluator())
        val fallback = fallbackSource.streams(VideoId(GATED_VIDEO_ID))
        check(fallback.channelId.value == GATED_CHANNEL_ID) {
            "yedek akış yanlış kanal: ${fallback.channelId.value}"
        }
        val fallbackHls = fallback.hlsUrl
            ?: throw IllegalStateException("web_embedded yedeği HLS vermedi (progressive'e düştü)")
        check(fallback.videoOptions.size >= 2) {
            "HLS kalite seçenekleri az: ${fallback.videoOptions.map { it.id }}"
        }
        check(fallback.hlsNsig.isNotEmpty()) { "yedekte n (nsig) eşlemesi boş" }
        val variantPlaylist = fetcher.execute(
            "GET", fallbackHls, mapOf("User-Agent" to listOf("eytb-canary")), null,
        )
        check(variantPlaylist.code in 200..299) { "varyant playlist HTTP ${variantPlaylist.code}" }
        val segmentRaw = String(variantPlaylist.body, Charsets.UTF_8)
            .lineSequence().map { it.trim() }.firstOrNull { it.startsWith("http") }
            ?: throw IllegalStateException("varyant playlist'te segment adresi yok")
        val segmentUrl = NsigUrls.rewrite(segmentRaw, fallback.hlsNsig)
        val segment = fetcher.execute(
            "GET", segmentUrl,
            mapOf("User-Agent" to listOf("eytb-canary"), "Range" to listOf("bytes=0-1023")),
            null,
        )
        check(segment.code in 200..299) {
            "segment HTTP ${segment.code} — n çözümü/yeniden yazımı bozuk olabilir"
        }
        check(segment.body.isNotEmpty()) { "segment gövdesi boş" }
        // 7b) **Kalite seçimi**: menüdeki en düşük varyantı ısrarla iste → seçilen akış o
        //     varyanta düşmeli (kimlik yetki değil; kapı `streams(video, option)` çağrısında
        //     yeniden karar verir). Varsayılan seçimle aynı videonun farklı varyantını kanıtlar.
        // "Otomatik" (ABR, ADR-0026) satırı yükseklik 0 taşır; seçim kanıtı için **somut
        // varyantlar** arasında en düşüğü seçilir (0.9.1: bu satır canary'yi yanlış kırmızıya
        // çeviriyordu — `beklenen=0 gelen=720`).
        val altOption = fallback.videoOptions.filter { it.height > 0 }.minByOrNull { it.height }
            ?: throw IllegalStateException("HLS kalite seçenekleri yok")
        val alt = fallbackSource.streams(VideoId(GATED_VIDEO_ID), altOption.id)
        check(alt.selectedVideoOption == altOption.id) {
            "kalite seçimi uygulanmadı: istenen=${altOption.id} seçilen=${alt.selectedVideoOption}"
        }
        check(alt.video.height == altOption.height) {
            "seçilen varyant yüksekliği yanlış: beklenen=${altOption.height} gelen=${alt.video.height}"
        }
        check(alt.hlsUrl != null) { "kalite seçiminde HLS adresi yok" }
        val ejsReport = checkYtDlpEjs(fetcher)

        // 8) **SABR protokolü** (ADR-0033): yedek yanıtının `serverAbrStreamingUrl` +
        //    `ustreamerConfig` ile tokensız UMP isteği. Token'sız SABR ilk 60 s medya verir,
        //    sonra `status=3` (attestation required) — canary **bu iki sınırı da** ölçer:
        //    (a) t=0 → HTTP 200 + `application/vnd.yt-ump` + medya > 0 + status ∈ {1,2};
        //    (b) t=60000 → status=3 ve medya=0 (sınır kaydıysa sunucu davranışı değişti).
        //    Protobuf/UMP şeması bozulduysa (a) kırılır: `sabrError`/`http`/`media=0`.
        //    Token üretimi (BotGuard/WebView) JVM'de yok; o yüzden attested akış cihazda kanıtlı.
        val sabrReport = checkSabrProtocol(fallbackSource, fetcher)

        // Kayıtlı fixture üretimi için (yalnız bu ortam değişkeni verilirse).
        System.getenv("EYTB_CANARY_RECORD")?.let { path ->
            java.io.File(path).writeText(
                buildString {
                    appendLine("# recorded by :canary:run from ${paged.channelId.value} on " +
                        java.time.Instant.now())
                    appendLine("# \"page\" lines separate recorded channelUploads pages, ids only")
                    listOf(page1, page2).forEachIndexed { index, recordedPage ->
                        appendLine("page ${index + 1}")
                        recordedPage.items.forEach { appendLine(it.videoId.value) }
                    }
                },
            )
        }

        return buildString {
            append("channel=${jawed.channelId.value} name=\"${jawed.name}\" ")
            append("video=${streams.videoId.value} title=\"${streams.title}\" ")
            append("audioProbe=$audioProbe videoProbe=$videoProbe ")
            append("$audioManifest $videoManifest ")
            append("$subtitleReport ")
            append("$noAdsReport ")
            append("feedItems=${page.items.size} hasNext=${page.next != null} ")
            append("paged=${paged.channelId.value} page1=${page1.items.size} ")
            append("page2=${page2.items.size} overlap=0 ")
            append("rss=${feed.videos.size} newest=${feed.newest?.videoId ?: "-"} ")
            append("fallback=${fallback.videoId.value} variants=${fallback.videoOptions.size} ")
            append("selected=${fallback.selectedVideoOption ?: "-"} nsig=${fallback.hlsNsig.size} ")
            append("segment=${segment.code} alt=${altOption.id}→${alt.video.itag} $ejsReport ")
            append("$sabrReport ")
            append("denied=${(denied.exceptionOrNull() as ContentDenied).reason} ")
            append("requests=${fetcher.requests.get()} pot=false")
        }
    }

    /**
     * **SABR/UMP protokol denetimi** (ADR-0033 bakım yükü): yedek yanıtından SABR alanlarını
     * alır, tokensız iki istek atar ve bekçileri kontrol eder:
     *
     * - t=0: `http=200`, `content-type application/vnd.yt-ump` (UMP çerçeveleme + protobuf
     *   şeması bozuksa burada kırılır), `media > 0`, `status ∈ {1,2}`.
     * - t=60000: tokensız sınır — `status=3` beklenir. Buradaki **değişim** (status ≠ 3 ya da
     *   medya gelmesi) hata değil, `sınır=değişti` notudur: o zaman token'sız akış tam video
     *   oynatabilir demektir ve `WebPoTokenProvider`'ın gerekliliği yeniden değerlenir.
     *
     * Yalnız sayılar döner; adres/imza yazılmaz.
     */
    private fun checkSabrProtocol(source: NewPipeContentSource, fetcher: JvmHttpFetcher): String {
        val probe = source.sabrProbe(VideoId(GATED_VIDEO_ID))
            ?: return "sabr=yok"
        val client = SabrClient(fetcher, probe.userAgent)
        fun ustreamer(): ByteArray =
            Base64.getUrlDecoder().decode(probe.ustreamerConfigB64.padEnd(
                probe.ustreamerConfigB64.length + (4 - probe.ustreamerConfigB64.length % 4) % 4, '=',
            ))
        val videoItag = probe.videoItags.firstOrNull()
        val audioItag = probe.audioItags.firstOrNull()
        if (videoItag == null || audioItag == null) return "sabr=format-yok"

        val first = client.send(
            probe.url,
            SabrAbrRequest(
                ustreamerConfig = ustreamer(),
                clientVersion = probe.clientVersion,
                playerTimeMs = 0L,
                videoItags = listOf(videoItag),
                audioItags = listOf(audioItag),
            ),
        )
        val status0 = first.streamProtectionStatus?.status
        val media0 = first.mediaBytes.values.sumOf { it.size.toLong() }
        check(first.httpCode == 200) { "SABR t=0 HTTP ${first.httpCode} (UMP/protokol bozuk olabilir)" }
        check(first.error == null) { "SABR t=0 hata: type=${first.error?.type} code=${first.error?.code}" }
        check(media0 > 0) { "SABR t=0 medya yok (parts=${first.partCount} status=$status0)" }
        check(status0 == StreamProtectionStatus.STATUS_OK ||
            status0 == StreamProtectionStatus.STATUS_ATTESTATION_PENDING) {
            "SABR t=0 beklenmeyen status=$status0"
        }

        // Tokensız sınır: 60 s ve sonrası. İstek aynı oturumun devamı gibi (cookie geri gönderilir).
        val limit = client.send(
            probe.url,
            SabrAbrRequest(
                ustreamerConfig = ustreamer(),
                clientVersion = probe.clientVersion,
                playerTimeMs = 60_000L,
                videoItags = listOf(videoItag),
                audioItags = listOf(audioItag),
                playbackCookie = first.nextCookie,
                selectedFormatItags = listOf(videoItag, audioItag),
            ),
        )
        val status60 = limit.streamProtectionStatus?.status
        val media60 = limit.mediaBytes.values.sumOf { it.size.toLong() }
        val boundaryMoved = !(status60 == StreamProtectionStatus.STATUS_ATTESTATION_REQUIRED && media60 == 0L)
        return "sabr=t0:http=${first.httpCode},media=$media0,status=$status0 " +
            "t60:status=$status60,media=$media60" + if (boundaryMoved) ",sınır=değişti" else ""
    }

    /**
     * yt-dlp-ejs çözücü scriptleri için **sürüm kontrolü** (ADR-0015 bakım yükü): bizimle
     * gömülü sürüm (`UPSTREAM.txt`) ile PyPI'daki en son sürüm karşılaştırılır.
     *
     * Eşik (ADR-0022): yeni sürüm varsa **yaş** belirleyicidir — gömülü sürüm [EJS_UPDATE_DAYS]
     * günden eskiyse canary **kırmızı** olur (güncelleme gecikmesi); değilse yalnız `UYARI:`
     * yazılır (rutin upstream yayını release'i durdurmaz). Karar [ejsUpdateDecision]'da —
     * saf kural, JVM testli.
     */
    private fun checkYtDlpEjs(fetcher: JvmHttpFetcher): String {
        val upstream = CanaryCheck::class.java
            .getResourceAsStream("/dev/eytb/data/ejs/UPSTREAM.txt")
            ?.use { it.readBytes().toString(Charsets.UTF_8) }
        fun field(key: String): String? = upstream?.lineSequence()
            ?.firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("$key=")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val bundled = field("version") ?: return "ejs=?"
        val released = field("released")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
        val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
        return try {
            val response = fetcher.execute(
                "GET", "https://pypi.org/pypi/yt-dlp-ejs/json",
                mapOf("User-Agent" to listOf("eytb-canary")), null,
            )
            if (response.code !in 200..299) return "ejs=$bundled (PyPI HTTP ${response.code})"
            val latest = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
                .find(String(response.body, Charsets.UTF_8))
                ?.groupValues?.getOrNull(1)
                ?: return "ejs=$bundled (PyPI sürümü okunamadı)"
            val age = released?.let { java.time.temporal.ChronoUnit.DAYS.between(it, today) }
            val decision = ejsUpdateDecision(
                bundledReleasedEpochDay = released?.toEpochDay(),
                todayEpochDay = today.toEpochDay(),
                latestIsNewer = latest != bundled,
            )
            when (decision) {
                EjsUpdate.UpToDate -> "ejs=$bundled (güncel)"
                EjsUpdate.UpdateSoon -> {
                    System.err.println(
                        "UYARI: yt-dlp-ejs yeni sürüm var: gömülü=$bundled (${released ?: "?"}, ${age ?: "?"}g) " +
                            "latest=$latest — güncelleme yordamı: data-extractor/src/main/resources/dev/eytb/data/ejs/UPSTREAM.txt",
                    )
                    "ejs=$bundled latest=$latest (YENİ SÜRÜM VAR; yaş=${age ?: "?"}g)"
                }
                EjsUpdate.UpdateOverdue -> throw IllegalStateException(
                    "yt-dlp-ejs güncellemesi gecikti: gömülü=$bundled (${released ?: "?"}, ${age ?: "?"}g) " +
                        ">= ${EJS_UPDATE_DAYS}g, latest=$latest — UPSTREAM.txt yordamıyla güncelle",
                )
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            "ejs=$bundled (PyPI kontrol edilemedi: ${e.javaClass.simpleName})"
        }
    }

    /**
     * **Reklamsızlık iddiası** (ticket 25) — "reklam yok" tesadüf değil, kontrol edilen bir
     * sonuç olsun.
     *
     * ## Neden bu üç iddia
     *
     * Reklam YouTube'da **oynatıcıya** enjekte edilir; biz oynatıcıyı kullanmıyoruz ve MPD'yi
     * kendimiz üretiyoruz, bu yüzden reklam yolu bugün yok. Bir gün olursa iki şekilde görünür
     * ve ikisi de burada kırmızı olur:
     *
     * 1. **Yapı**: manifest ikinci bir `Period`/`Representation`/`BaseURL` taşımaya başlar ya da
     *    adres izinli host'un (`*.googlevideo.com`) dışına çıkar → [DashManifestAudit].
     * 2. **Süre**: akışın kendisine reklam dikilir; o zaman yapı temiz kalır ama **süre uzar**
     *    (15 s pre-roll → 10:00 video 10:15 görünür) → [StreamDurations]. Bu yüzden dört sayı
     *    videonun süresiyle karşılaştırılıyor: iki akış ve iki manifest.
     *
     * Sürelerden biri bilinmiyorsa iddia **kurulmaz** (`unknown`) — uydurma kırmızı, kırmızının
     * kendisini değersizleştirirdi. Ama gizlenmez: `unknowns=[...]` olarak rapora yazılır.
     */
    private fun verifyNoAds(streams: VideoStreams): String {
        val audioMpd = DashManifestAudit.audit(streams.audioDashManifest)
            .requireClean("ses DASH manifesti")
        val videoMpd = DashManifestAudit.audit(streams.videoDashManifest)
            .requireClean("video DASH manifesti")

        // Videonun süresi tek referans: extractor'ın `StreamInfo.getDuration()`'ı.
        val referenceMs = streams.durationSeconds * 1000
        val claims = listOf(
            "audio" to streams.audio.durationMs,
            "video" to streams.video.durationMs,
            "audioMpd" to audioMpd.mediaPresentationDurationMs,
            "videoMpd" to videoMpd.mediaPresentationDurationMs,
        )

        val problems = claims.flatMap { (label, actualMs) ->
            StreamDurations.problems(label, referenceMs, actualMs)
        }
        check(problems.isEmpty()) {
            "${streams.videoId.value}: süre iddiası tutmadı — reklam eklenmiş akış şüphesi: " +
                problems.joinToString(" | ")
        }

        val unknowns = claims
            .filter { (_, actualMs) ->
                StreamDurations.verdict(referenceMs, actualMs) == StreamDurations.Verdict.UNKNOWN
            }
            .map { (label, _) -> label }

        return buildString {
            append("noAds=ok duration=${referenceMs}ms ")
            claims.forEach { (label, actualMs) ->
                append("${StreamDurations.describe(label, referenceMs, actualMs)} ")
            }
            append("${audioMpd.describe("audioMpdAudit")} ${videoMpd.describe("videoMpdAudit")} ")
            append("unknowns=${unknowns.ifEmpty { listOf("none") }.joinToString(",")}")
        }
    }

    /**
     * Altyazı adımı (ticket 16).
     *
     * İki katman:
     * 1. **Yapısal**: kimlik benzersiz, dil etiketi dolu, mime beyaz listede
     *    (`SubtitleTrack.SUPPORTED_MIME_TYPES`), adres `https`.
     * 2. **Gerçek gövde**: ilk parçaya `Range`siz GET → 200 ve gövde gerçekten bir altyazı
     *    (`WEBVTT` ya da TTML `<tt`). Bu olmadan "extractor altyazı veriyor" iddiası,
     *    adresin 403/429 döndüğü durumu gizlerdi.
     *
     * Liste boşsa **durdurmaz**: `subtitles=none`. "Bu video altyazısız" bilgisi
     * yeşil canary'yi kırmızıya çevirmemeli.
     */
    private fun verifySubtitles(tracks: List<SubtitleTrack>): String {
        if (tracks.isEmpty()) return "subtitles=none"

        check(tracks.map { it.id }.toSet().size == tracks.size) {
            "altyazı kimlikleri benzersiz değil: ${tracks.map { it.id }}"
        }
        tracks.forEach { track ->
            check(track.languageTag.isNotBlank()) { "altyazı dil etiketi boş: ${track.id}" }
            check(track.label.isNotBlank()) { "altyazı etiketi boş: ${track.id}" }
            check(track.mimeType in SubtitleTrack.SUPPORTED_MIME_TYPES) {
                "altyazı mime beyaz listede değil: ${track.mimeType}"
            }
            check(track.url.startsWith("https://")) { "altyazı adresi https değil: ${track.url}" }
        }

        val first = tracks.first()
        val body =
            HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build()
                .send(
                    HttpRequest.newBuilder(URI.create(first.url))
                        .timeout(Duration.ofSeconds(30))
                        .GET()
                        .build(),
                    HttpResponse.BodyHandlers.ofString(),
                )

        check(body.statusCode() == 200) { "altyazı adresi ${body.statusCode()} döndü" }
        val text = body.body()
        check(text.contains("WEBVTT") || text.contains("<tt")) {
            "altyazı gövdesi ayrıştırılabilir metin değil (${text.length}B)"
        }

        // Gövdenin **şekli** de raporlanır: Media3'ün `TtmlParser`'ı `<tt>` kökü ve `<p>`
        // cue'ları arıyor. Yalnız "200 döndü" demek, boş ya da biçimsiz bir gövdeyi de
        // yeşil gösterirdi.
        val cues = Regex("<p[\\s>]").findAll(text).count()
        check(cues > 0) { "altyazı gövdesinde hiç cue yok (<p>): ${text.length}B" }

        return "subtitles=${tracks.size} first=${first.languageTag}/${first.mimeType} " +
            "body=${text.length}B cues=$cues"
    }

    /** Medya URL'inden gerçekten bayt geldiğini doğrular: 2xx + beklenen uzunluk. */
    private fun probe(url: String): String {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .GET()
            .build()

        val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build()
        var response: HttpResponse<ByteArray>? = null
        var attempt = 0
        while (response == null) {
            attempt++
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
            } catch (e: HttpTimeoutException) {
                if (attempt >= 2) throw e
            }
        }

        val code = response.statusCode()
        val bytes = response.body().size
        check(code == 206 || code == 200) { "medya URL'i $code döndü" }
        check(bytes == PROBE_BYTES) { "medya gövdesi ${bytes}B, beklenen ${PROBE_BYTES}B" }
        return "$code/${PROBE_BYTES}B"
    }
}

/** yt-dlp-ejs güncelleme eşiği (gün) — ADR-0022. */
internal const val EJS_UPDATE_DAYS: Long = 30

/** yt-dlp-ejs sürüm karşılaştırması sonucu (ADR-0022). */
internal enum class EjsUpdate {
    /** PyPI'daki son sürüm gömülüyle aynı: yapılacak bir şey yok. */
    UpToDate,

    /** Yeni sürüm var ama gömülü sürüm henüz eşiği aşmadı: uyarı, canary kırmızı değil. */
    UpdateSoon,

    /** Yeni sürüm var ve gömülü sürüm eşiği aştı: canary kırmızı (güncelleme gecikti). */
    UpdateOverdue,
}

/**
 * yt-dlp-ejs güncelleme kararı — saf kural (ADR-0022). [latestIsNewer] false ise güncel;
 * true ise gömülü sürümün yaşı (`today − released`, gün) [thresholdDays] ve üstüyse kırmızı,
 * altındaysa uyarı; yayın tarihi bilinmiyorsa (`null`) yalnız uyarı (kırmızı için kanıt yok).
 */
internal fun ejsUpdateDecision(
    bundledReleasedEpochDay: Long?,
    todayEpochDay: Long,
    latestIsNewer: Boolean,
    thresholdDays: Long = EJS_UPDATE_DAYS,
): EjsUpdate {
    if (!latestIsNewer) return EjsUpdate.UpToDate
    val released = bundledReleasedEpochDay ?: return EjsUpdate.UpdateSoon
    return if (todayEpochDay - released >= thresholdDays) EjsUpdate.UpdateOverdue else EjsUpdate.UpdateSoon
}
