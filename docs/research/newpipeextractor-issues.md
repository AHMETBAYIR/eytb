# NewPipeExtractor PR/issue taraması (2026-12-16)

Kaynak: `TeamNewPipe/NewPipeExtractor` GitHub API'si, **tüm** kayıtlar (574 issue + 983 PR = 1 557)
başlık/gövde/etiket/durum/tarih olarak çekildi; 32 açık PR'ın tamamı, 2026'da güncellenen tüm
YouTube başlıklı kayıtlar ve anahtar kelime taramaları (SABR, serverAbr, adaptiveFormats,
web_embedded, poToken/bgutil, LOGIN_REQUIRED/not a bot, 403/429, made-for-kids, n-sig/nsig)
incelendi; ilgili ~20 kaydın gövdesi + yorumları okundu. Sayılar: **153 açık issue, 32 açık PR
(8'i taslak)**; en son sürüm **v0.27.1** (2026-11-10); `dev` @ `38c4af2` (2026-12-15) — bu, bizim
fork'un (AHMETBAYIR/NewPipeExtractor) tabanıyla aynı; fork üstünde 3 yama commit'i var
(`a621227`, `9d200f9`, `6b359f8`). Yani şu an upstream'den alınacak yeni commit yok.

## 1. Upstream'in mevcut durumu (kod + PR'lardan)

- **Akış istemcisi yalnız `VISIONOS`** (`YoutubeStreamExtractor.fetchVisionOsClient`), künye için
  `WEB` istemcisi (`fetchWebClientMetadataAndSetThumbnails`); `WEB_EMBEDDED`, `ANDROID`, `IOS`,
  `TVHTML5` istemcileri **kaldırıldı** (#1529, #1438). `PoTokenProvider` arayüzü duruyor ama
  sağlayıcı yok; NewPipe uygulaması da yok.
- **SABR yok**: URL'siz `adaptiveFormats` yalnız itag 18 kalırsa oynatılabiliyor; SABR protokolü
  istemcide yok (kodda `serverAbrStreamingUrl` yok). `lastModified`, `xtags`, `isDrc` çıkarımı
  eklenmiş (#1412: "required for initiating SABR playback").
- **n-sig**: `YouTubeThrottlingParameterUtils` Rhino JS yorumlayıcısıyla; #1545 (Eki 2026) n-sig
  ayrıştırmasını yt-dlp-ejs'in `nsig.ts`'ine göre güncelledi, #1443 (Oca 2026) parse/step
  düzeltmesi. Yine de #1339 "n-parameter deobfuscation not working" hâlâ açık (bakım yükü).
- **Yaş/bot kapısı**: `LOGIN_REQUIRED` → `SignInConfirmNotBotException`/`SignInRequiredException`
  (özel hata #1352). `web_embedded` istemcisi "poToken kimse üretemiyor" gerekçesiyle kaldırıldı;
  yaş kısıtlı videolar için de kullanılmıyor (#1529).
- **Made-for-kids**: `VISIONOS` bu videolara `UNPLAYABLE` dönüyor; şu an upstream'de çözüm yok,
  yalnız iki PR var (aşağıda).

## 2. Kronolojik özet (bizim işimizi doğrudan ilgilendirenler)

| Tarih | Kayıt | Durum | Ne diyor / bizim için anlamı |
|---|---|---|---|
| 2025-05 | PR #1297 | M | SABR-only yanıtta çökme düzeltildi; `WEB` istemcisi akış URL'leri için bırakıldı. |
| 2025-02 | PR #1272 | M | `PoTokenProvider` + istemci matrisi + `visitorData`; `PoTokenProvider` bugün etkisiz. |
| 2025-02 | PR #1247 | kapalı | Potoken uygulaması (birleştirilmedi, #1272 öne geçti). |
| 2025-07 | issue #1339 | **açık** | n-param çözümü çalışmıyor; alimima yorumu: yt-dlp'nin JS yorumlayıcısı yetmiyor, ejs/Deno/Node yolu (PR 14157) referans. Bizim yt-dlp-ejs + WebView çözümümüz bu boşluğu kapatıyor. |
| 2025-11 | PR #1412 | M | `lastModified`, `xtags`, `isDrc` çıkarımı — SABR için gerekli alanlar. |
| 2026-01 | PR #1438 | M | "page reload required" hatası + **TVHTML5 kaldırıldı** (yt-dlp'nin ölü `tv` 7.20260707'siyle aynı yıl). |
| 2026-01 | PR #1443 | M | n-sig ayrıştırma + zaman damgası düzeltmeleri. |
| 2026-02 | issue #1392 | **açık** | **Video-ID'ye bağlı poToken** (visitorData yerine); yt-dlp PR 14471 + FreeTube PR 8137 referansı. Bizim `WebPoTokenProvider`'ın `CONTENT` bağlamasıyla aynı yön. |
| 2026-05 | issue #1500 | **açık** | "`WEB_EMBEDDED_PLAYER` + JS imza çözümü ile oynatılabilir URL" — tam bizim yedek yolumuz; yorum yok. |
| 2026-05→06 | PR #1498, #1499 | kapalı | `ANDROID_VR` fallback / canlı yayın HLS-DASH önerileri; #1508 lehine kapatıldı. |
| 2026-06 | PR #1508 | M | **SABR zorlamasına karşı başka istemci**: akışlar `VISIONOS`'a geçti; HLS/DASH manifest-only akışlara izin; kids videoları desteklenmiyor. NewPipeExtractor'ın bugünkü `VISIONOS` akışı buradan. |
| 2026-08 | PR #1529 | M | `ANDROID`, `IOS`, `WEB_EMBEDDED` kaldırıldı ("poToken üretilemiyor"); **DASH yalnız canlıda, kids videoları SABR desteklenene dek oynatılamaz** notu. Bizim fork `web_embedded`'ı ayrı sınıfta yeniden eklediği için bu PR'la çakışmıyor. |
| 2026-08 | issue #1528 | açık | "360p'de takılı, bg-helper çalışıyor" — **Piped** kurulumu raporu; NewPipeExtractor yorumu yok (0 yorum). Bizim ölçümümüzle ilgisiz. |
| 2026-09→10 | PR #1545 | M | n-sig ayrıştırması yt-dlp-ejs `nsig.ts`'den uyarlandı. |
| 2026-10 | PR #1520 / issue #872 | M | Web istemci sürümü `sw.js_data`'dan (ekstra sayfa isteği olmadan); bizim `WebEmbeddedPlayer`'ı etkilemez (istemci sürümü embed yanıtının `INNERTUBE_CLIENT_VERSION`'ından). |
| 2026-11 | PR #1568 | **açık taslak** | **Akış API refactor'ü** (AudricV; TobiGr rebase'ledi, 93 dosya +6006/−4903). YouTube için: 3D/360/8K, surround ses, tüm istemcilerin akışlarını birlikte verme, **fallback URL + HTTP başlıkları + son kullanma zamanı**, canlı adaptif ses/video, **SABR akışlarını çıkarma (yalnız extraction tarafı; protokol istemcide)**, DRM eleme. Yorum: "takım içinden biri devam ettirsin, SABR'ı desteklemek için bloke olmasın; kullanımı giderek zorunlu hale geliyor." |
| 2026-12-12/13 | PR #1597 | kapalı (birleştirilmedi) | Kids videolarında `VISIONOS` `UNPLAYABLE` → **`IOS_PRODUCER`** yedeği (yt-dlp'nin `ios_producer`'ı gibi; H.264 ≤1080p + AAC, altyazı yok, poToken/JS yok). Katkı kuralları (AI politikası) ihlali nedeniyle kapatıldı. |
| 2026-12-14 | PR #1600 | **açık** | Aynı `IOS_PRODUCER` yedeği, temiz yazılmış (+3329/−2124, birleştirilebilir); örneklem: 100 videoda 360p+AAC 74→100, kids 25/25, hata türleri korunuyor. Henüz inceleme yok. |

Açık kalan diğer ilgili kayıtlar: **#1366** (altyazı için PoToken — bize gerekmez, hesap yok),
**#1444** (`ContentNotAvailableException`'ın "içerik yok" ile "çıkarılamadı"yı ayırt etmesi —
bizim fallback tetikleme mantığını ilgilendirir), **#858** (HLS/DASH/progressive akış modeli —
#1568'in dayanağı), **#1558** (yorum yanıtı continuation hatası; bize uzak), **#1432** (YT Music
önerileri normal YouTube'dan; akışlarla ilgisi dolaylı), **#1602** (otomatik bölümler, açık PR;
işimize yaramaz), **#1382** (nanojson güncellemesi; bizim pin `e9d656…` ile aynı aile).

## 3. Sonuçlar — eytb ve NewPipe fork'u için

1. **SABR'da yalnız biz varız**: NewPipeExtractor'da SABR kodu yok; #1568 bile SABR'ı yalnız
   "çıkarım tarafında" destekliyor ve protokolü istemciye bırakıyor. eytb'nin `SabrUmp/SabrProto/
   SabrClient/SabrDataSource` hattı ile cihaz kanıtı (`path=SABR_VOD`, status=1, 60 s sonrası)
   bu boşluğu dolduruyor. **#1568 birleşirse** bizim `WebEmbeddedPlayer` yamamız (adaptive URL'siz
   formatlar + SABR config) yeni `Stream` modeline uyarlanmalı; çakışma riski yüksek (93 dosya).
   Şimdilik izleme yeterli; fork tabanı `38c4af2` upstream `dev` ile aynı.
2. **`web_embedded` upstream'de yok** (#1529); bizim fork'ta ayrı sınıf + ejs çözücü olarak
   duruyor, bu yüzden upstream birleştirmeleri kolay. Upstream'e katkı olarak #1500'ün kapandığı
   bir ortamda `web_embedded` + ejs'i önermek mümkün ama son kullanıcı hesabı/PO-token tartışması
   nedeniyle zor; en azından #1528/#1500 gibi kayıtlara referans verilebilir.
3. **Made-for-kids**: upstream'de açık çözüm yok; #1597 (AI politikası nedeniyle kapalı) ve #1600
   (açık, inceleme bekliyor) `IOS_PRODUCER` yedeğini öneriyor — poToken/JS gerektirmeyen, H.264
   ≤1080p + AAC, altyazısız. Bizim NewPipe fork'unda ve eytb'de bu videoların nasıl davrandığı
   **ölçülmedi**: eytb'nin `web_embedded` yedeği `UNPLAYABLE` durumunda tetikleniyor mu
   (`SignInRequired/ContentNotAvailable` yakalama), yoksa `PlayerFailure` kartı mı çıkıyor?
   Eğer çıkmıyorsa fork'a küçük bir `IOS_PRODUCER` yedeği eklemek (yt-dlp'nin yaptığı gibi) kids
   videolarını açar; eytb tarafında da yedek yoksa NewPipeExtractor'ın yeni sürümünü beklemek
   gerekir. **Öneri: önce cihazda bir kids videosu ile dene; gerekiyorsa fork'a cherry-pick.**
4. **Video-ID'ye bağlı PO token** (#1392): upstream'de yalnız feature isteği; bizim
   `CONTENT` (videoId) bağlamamız doğru yön. `WebEmbeddedPlayer` fallback'te Rhino n-sig
   deobfuscation'ı atlamamız (#1339'un baypası) zaten yapılı; #1545'in yeni ayrıştırması fork
   tabanında var, ama bizim ejs çözücümüz Rhino'ya bağımlı değil.
5. **`EXTRA_CLIENTS` önerimiz upstream'le tutarlı**: #1438 `TVHTML5` 7.x'i kaldırdı (yt-dlp'de
   ölü), #1508 `VISIONOS`'u ana akış yaptı; yt-dlp çalışmamızdaki `tv_samsung` (TVHTML5 5.20260707)
   upstream'de yok. Fork'a eklenecekse Katmanlı yedek zincirinin kaynağı yt-dlp kalır.
6. **Aksiyon listesi (kısa)**: (a) fork'ta periyodik `git fetch origin dev` — şu an yeni commit
   yok; (b) #1568 ve #1600'ı izle (birleşirse fork merge'ü + eytb `SabrStreams` uyarlaması);
   (c) eytb'de kids videosu + canlı yayın + yaş kısıtlı video davranışını ölç (fallback
   tetikleniyor mu); (d) gerekirse fork'a `IOS_PRODUCER` yedeği (küçük, poToken'sız).
