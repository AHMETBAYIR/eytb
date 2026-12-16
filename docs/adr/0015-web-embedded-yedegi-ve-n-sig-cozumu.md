# web_embedded yedeği ve n-sig çözümü (LOGIN_REQUIRED videolar)

## Bağlam

Bazı kanalların videoları YouTube'un istemci kapısında `LOGIN_REQUIRED` (ya da `UNPLAYABLE`)
dönüyor — örnek: Murat Özdemir kanalı (`UCLVKHszr1tVpK-lZdQrWjEw`), 2026-12-15 ölçümü.
NewPipeExtractor v0.27.1 yalnız **VisionOS** istemcisini kullanıyor; aynı cihaz ve ağdan aynı
videoyu WEB ve TV istemcileri de `LOGIN_REQUIRED` döndürdü. `curl_cffi` ile tarayıcı TLS parmak
izi taklidi de yetmedi (watch sayfası `LOGIN_REQUIRED`). Extractor'ın `setPoTokenProvider`
kancası boş (no-op).

Ölçülen (yt-dlp `--print-traffic`, 2026-12-15): yt-dlp `web_embedded` istemcisini
(`WEB_EMBEDDED_PLAYER`, istemci no 56) kullanıyor ve bu istemci aynı videoyu **hesapsız,
PoToken'sız** veriyor: `status=OK`, `streamingData.formats[0]` itag 18 (360p, ses+görüntü
muxed) + `hlsManifestUrl`. İsteğin tarifi:
1. `GET /embed/<video>?html5=1` — `Referer: https://www.reddit.com/` (YouTube dışı herhangi
   bir adres); yanıttaki `Set-Cookie` çerezleri toplanır.
2. Sayfadan `INNERTUBE_CONTEXT`, `INNERTUBE_CLIENT_VERSION`, `jsUrl`,
   `WEB_PLAYER_CONTEXT_CONFIGS…encryptedHostFlags` okunur.
3. `GET jsUrl` → player JS'i (hem `signatureTimestamp` hem `n` çözümü için).
4. `POST /youtubei/v1/player?prettyPrint=false` — bağlama `hl=en`, `timeZone=UTC`,
   `utcOffsetMinutes=0`, `acceptHeader`, `thirdParty.embedUrl` eklenir;
   `contentPlaybackContext`'te `html5Preference`, `signatureTimestamp`, `encryptedHostFlags`;
   `contentCheckOk`/`racyCheckOk`; `X-Goog-Visitor-Id` + çerezler.
5. Akış adresindeki **`n` (nsig) parametresi** player JS'inin içindeki fonksiyonla
   dönüştürülmeden googlevideo **HTTP 403** döner (ham URL 403, çözülmüş URL 206; `n`'i silmek
   de 403). Çözüm için yt-dlp'nin `yt-dlp-ejs` çözücü scriptleri (`yt.solver.lib.min.js` +
   `yt.solver.core.min.js`, 12+139 KB) kullanıldı: JS motoru olarak **WebView (V8)** — Rhino
   `class` sözdizimini kaldıramıyor, iki QuickJS Android paketi ejs ön işlemesini 60+ sn'de
   bitiremedi (ANR); aynı script WebView'da **~0.6 sn** (cihazda ölçüldü).

## Karar

- `:data-extractor/NewPipeContentSource.streams` `ContentNotAvailableException` (ve
  `SignInConfirmNotBotException`) yakaladığında önce **web_embedded yedeği** denenir
  (`WebEmbeddedPlayer`). Yedek başarısızsa asıl hata / `SignInRequiredException` korunur
  (oynatıcı ekranındaki "oturum doğrulaması" kartı yine gösterilir).
- **HLS yol**: yanıttaki `hlsManifestUrl` (master) çekilir, varyantlar (`#EXT-X-STREAM-INF` →
  itag/yükseklik/kodek/bant genişliği) ayrıştırılır. Varyantlar `TrackSelector` üzerinden kalite
  menüsüne (`VideoOption.idOf(itag)`, öl. `video-300` 720p) dönüşür; seçim `streams(video, option)`
  ile geri gelir. Oynatma **seçilen varyantın playlist'i** + `VideoStreams.hlsUrl`/`hlsNsig`
  ile `SourcePath.HLS_VOD`'a gider; playlist metnindeki ve parça adreslerindeki `n` değerleri
  `:playback/NsigRewriteDataSource` ile okuma sırasında `hlsNsig` eşlemesiyle değiştirilir.
  Varyant yoksa **tek dosyalık (muxed) progressive** itag 18 (360p) döner:
  `VideoStreams.progressiveUrl` → `SourcePath.PROGRESSIVE_SINGLE`.
- **Çözülmüş `n` tekrar çözülmez** (ölçüldü 2026-12-15): YouTube, çözülmüş `n` ile istenen
  playlist metninde varyant/segment adreslerini çözülmüş değerle döndürüyor; bu değeri yeni
  "ham" sanıp ikinci kez çözmek yanlış değer üretir ve segment 403 yer (`covered()` kuralı).
- `n` çözümü `:data-extractor/YoutubeNsigSolver` (yt-dlp-ejs protokolü, scriptler modül
  kaynaklarında) + `:data-extractor/JsEvaluator` arayüzü üzerinden yapılır; `:app` bunu
  `WebViewJsEvaluator` (WebView/V8) ile uygular. `:data-extractor` hiçbir JS motoruna bağlı
  kalmaz (JVM testlerinde sahte değerlendirici).
- Ek istemciler (o gün `android_vr → ios → tv → mweb`; bugünkü zincir **ADR-0017** ek'inde: `tv_samsung → visionos → mweb`), HLS→progressive düşüşü ve kanal sayfası RSS
  yedeği ayrı bir katman olarak **ADR-0017**'de tanımlandı.
- **Hesap/giriş yoktur, çerez saklanmaz, TLS parmak izi taklidi yapılmaz** (ADR-0002'nin
  "tarayıcı taklidi yok" maddesi geçerli). Yedek yalnız gömme oynatıcı istemcisinin herkese
  açık player çağrısıdır; çerezler yalnız o çağrı zinciri boyunca bellek içinde taşınır.

## Sınırlar

- HLS varyantları 144p…1080p gelir; **ürün tavanı** uygulanır (`TrackSelector.MAX_VIDEO_HEIGHT=720`,
  veri tasarrufunda 480) — yedek videolarda 720p ve altı sunulur.
- **Altyazı**: `web_embedded` yanıtındaki `captions…captionTracks` → `SubtitleTrack` (ADR-0020;
  `Subtitles.ofRaw`, `baseUrl` + `&fmt=ttml`). HLS ve progressive yolda `SubtitleSources`'a girer.
- Bu videolarda **indirme yoktur** (`downloadOptions` boş).
- HLS yoksa/başarısızsa 360p progressive itag 18 oynar.
- Yedek başarısız olursa (ağ, motor yok, `status != OK`) davranış eskisiyle aynıdır:
  `SignInRequired` kartı.

## Consequences

- `:gate/VideoStreams`'a alanlar (`progressiveUrl`, `hlsUrl`, `hlsNsig`) ve saf
  `gate/NsigUrls` (sorgu `n=` + yol `/n/…/` + playlist metni yeniden yazımı) eklendi;
  `:playback/SourcePath`'e `PROGRESSIVE_SINGLE` ve `HLS_VOD`, `:playback/NsigRewriteDataSource`
  (playlist metnini belleğe alıp yeniden yazar, segmentleri akıtır) eklendi; `PlaybackService`
  logu `hlsVod=` ve `tek=` alanlarını yazıyor.
- `:data-extractor` bağımlılıklarına `nanojson` (compile) girdi; ejs scriptleri
  `dev/eytb/data/ejs/` altında (lisansları `docs/ATTRIBUTION.md`).
- Cihaz kanıtı (2026-12-15, OnePlus Android 16): `op tracks j6F-bXTR2K0` → 3 varyant
  (`video-300` 720p, `video-93` 360p, `video-91` 144p), seçili `video-300`; oynatma
  `path=HLS_VOD itag=95 res=1280x720 avc1.64001F`, `isPlaying=true`, `position` ilerliyor
  (ekran görüntüsü); `option=video-93` ile 360p (`avc1.4D401E`) seçiliyor. Çözücü iki çağrı
  (player yanıtı + varyant playlist segmenti) `webview yt-solver: ~2.17 MB → 522/540 ms`.
  Progressive yol (HLS'siz) önceki sürümde kanıtlanmıştı (`PROGRESSIVE_SINGLE`, 640x360).
