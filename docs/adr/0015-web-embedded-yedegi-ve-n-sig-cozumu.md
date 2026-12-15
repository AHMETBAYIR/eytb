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
- Yedek akış **tek dosyalık (muxed) progressive** olarak döner: `VideoStreams.progressiveUrl`
  (itag 18, 360p). Oynatma `StreamSources.singleProgressive` → tek `ProgressiveMediaSource`,
  `SourcePath.PROGRESSIVE_SINGLE`.
- `n` çözümü `:data-extractor/YoutubeNsigSolver` (yt-dlp-ejs protokolü, scriptler modül
  kaynaklarında) + `:data-extractor/JsEvaluator` arayüzü üzerinden yapılır; `:app` bunu
  `WebViewJsEvaluator` (WebView/V8) ile uygular. `:data-extractor` hiçbir JS motoruna bağlı
  kalmaz (JVM testlerinde sahte değerlendirici).
- **Hesap/giriş yoktur, çerez saklanmaz, TLS parmak izi taklidi yapılmaz** (ADR-0002'nin
  "tarayıcı taklidi yok" maddesi geçerli). Yedek yalnız gömme oynatıcı istemcisinin herkese
  açık player çağrısıdır; çerezler yalnız o çağrı zinciri boyunca bellek içinde taşınır.

## Sınırlar

- Yedek akış **360p**'dir; kalite seçenekleri (`videoOptions`), indirme (`downloadOptions`) ve
  altyazı **sunulmaz** (boş liste = "seçenek sunulmuyor").
- HLS manifesti yedekte de gelir, ancak HLS parçaları da `n` çözümü ister; playlist'lerin
  çalışma anında yeniden yazılması gerekir — ilk sürümde progressive itag 18 yeterli görüldü.
- Yedek başarısız olursa (ağ, motor yok, `status != OK`) davranış eskisiyle aynıdır:
  `SignInRequired` kartı.

## Consequences

- `:gate/VideoStreams`'a `progressiveUrl` alanı, `:playback/SourcePath`'e `PROGRESSIVE_SINGLE`
  eklendi; `PlaybackService` logu `tek=` alanını yazıyor.
- `:data-extractor` bağımlılıklarına `nanojson` (compile) girdi; ejs scriptleri
  `dev/eytb/data/ejs/` altında (lisansları `docs/ATTRIBUTION.md`).
- Cihaz kanıtı (2026-12-15, OnePlus Android 16): `op tracks j6F-bXTR2K0` →
  `itag 18, 640x360, mime video/mp4`; oynatma `path=PROGRESSIVE_SINGLE`, `isPlaying=true`,
  `position` ilerliyor; çözücü `webview yt-solver: 2174415 B → 588 ms`.
