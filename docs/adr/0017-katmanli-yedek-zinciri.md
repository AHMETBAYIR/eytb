# Katmanlı yedek zinciri: ek InnerTube istemcileri, HLS→progressive düşüşü, kanal sayfası RSS yedeği

## Bağlam

ADR-0015 ile `LOGIN_REQUIRED` videolar için `web_embedded` yedeği (HLS + kalite menüsü, HLS
yoksa 360p progressive) ve ADR-0016 ile süresi dolmuş adres yenilemesi geldi. Kalan boşluklar:

1. `web_embedded` akış veremezse (YouTube o istemciyi kısar / video için farklı istemci
   gerekir) elde başka deneme yoktu.
2. HLS yolu seçildiğinde `progressiveUrl` **boş bırakılıyordu**: aynı yanıtta itag 18 (360p)
   varken HLS oynatma sırasında hata verirse (segment 403/format/demux) kullanıcıya kart
   gösteriliyordu.
3. Kanal sayfası tamamen extractor'a bağlıydı: `channelUploads` ilk sayfası çıkarılamazsa
   kanal boş görünüyordu; oysa herkese açık Atom akışı (RSS, `RssChannelFeed`) aynı modülde
   zaten vardı ve son ~15 videoyu verir.

## Karar

### 1. Ek InnerTube istemci zinciri (`WebEmbeddedPlayer`)
`web_embedded` (56) kullanışlı akış vermezse sırayla **android_vr (28) → ios (5) → tv (7) →
mweb (2)** denenir; ilk akış veren kazanır (`Embedded.client` hangisi olduğunu taşır).

> **Not (2026-12-16):** zincir değişti — `tv_samsung → visionos → mweb`; bkz. dosya sonundaki
> "Ek (2026-12-16)".
İstemci tablosu yt-dlp `_base.py` `INNERTUBE_CLIENTS`'tan (2026-12); embed sayfasından alınan
`visitorData` + player JS'ten çıkan `sts` ortaktır, ortak `parseResponse` akışı süzer.

**Ölçüm (2026-12-15, Murat videosu `j6F-bXTR2K0`):** android_vr, ios, tv, mweb, web_safari —
hepsi `LOGIN_REQUIRED` döndü; yalnız `web_embedded` akış verdi. Zincir bu yüzden bir **sigorta**dır:
bugünkü videoda kazanan değişmez, başka video/gün devreye girebilir. Sürümler eskirse o istemci
ret verir ve zincir ilerler.

### 2. HLS → progressive düşüşü (`StreamSources.progressiveFallback` + `StreamFallbackPolicy`)
`web_embedded` yanıtı HLS varyantıyla birlikte itag 18'i de verdiğinde `VideoStreams`
**ikisini birlikte** taşır (`hlsUrl` + `progressiveUrl`). `resolveStreams`, HLS yolu seçildiyse
progresif yedek `MediaSource`'u da kurar (`Resolution.Ready.fallbackSource`).

`onPlayerError` sırası:
1. `UrlRefreshPolicy` (ADR-0016) — süresi dolmuş adres (403/404/410) ise **bir kez yenile**.
2. `StreamFallbackPolicy` — yedek kaynak varsa ve aynı hazırlama neslinde ilk kez ise
   **progressive itag 18'e düş** (aynı video, son sağlam karedeki konum, `playWhenReady` korunur;
   yeniden ağ isteği yok, kaynak hazırlamada kuruldu). Log: `HLS hatası → progressive yedeğe düşülüyor`.
3. Aksi hâlde hata kartı (eski davranış).

Döngü yoktur: aynı nesilde ikinci düşüş reddedilir; düşüş de başarısızsa kart çıkar.

### 3. Kanal sayfası RSS yedeği (`NewPipeContentSource.channelUploads`)
İlk sayfada extractor istisna atarsa ya da boş sayfa döndürürse `RssChannelFeed`'in son ~15
videosu `UploadsPage`'e çevrilir: başlık + yayın tarihi RSS'ten; `durationSeconds = 0` (arayüz
süre rozetini gizler), `thumbnailUrl = null`, `next = null` (sayfalama yok), `degraded = true`.
RSS de yoksa asıl hata dışarı çıkar (davranış değişmez). Yol kapıdan geçer: bu metot yalnız
izinli kanal için çağrılır; video akışı yine `streams()` anında kapıdan geçer (ADR-0001).
Sonraki sayfalarda (cursor != null) RSS yedeği yoktur — sayfa extractor'ın işidir.

## Consequences

- `data-extractor/WebEmbeddedPlayer`: `ExtraClient` tablosu, ortak `parseResponse`/`toEmbedded`;
  `Embedded.client`. Testler: istemci sırası (56 → 28 → 5) ve tümü ret → `null`.
- `data-extractor/NewPipeContentSource`: HLS dalında `progressiveUrl = e.progressiveUrl`;
  `rssUploadsFallback` (internal, testli); `channelUploads` ilk sayfa yolu ayrıldı.
- `playback/StreamSources.progressiveFallback`; `playback/StreamFallbackPolicy` +
  `StreamFallbackPolicyTest` (4 test); `PlaybackService`: `Resolution.Ready.fallbackSource`,
  `currentFallbackSource`, `progressiveFallbackGeneration`, `tryProgressiveFallback`, "kaynak
  hazır" loguna `yedek=` alanı (`tek=` artık seçilen yolun `PROGRESSIVE_SINGLE` olup olmadığını yazar).
- Test: data-extractor 91/0 (RssUploadsFallbackTest, WebEmbeddedPlayerTest +2), playback 197/0.
- Cihaz kanıtı (2026-12-15): `web_embedded` refactoründen sonra Murat videosu HLS ile oynuyor
  (`path=HLS_VOD ... yedek=PROGRESSIVE_SINGLE`); HLS hatası cihazda yapay olarak tetiklenmedi
  (karar birim testli), RSS yedeği ağ kesintisi simülasyonuyla canary/cihazda ayrıca denenmedi.

## Ek (2026-12-16): zincir yenilendi (`yt-dlp-study` §9A, commit `0402e60`)

- Zincir artık **`web_embedded` (56) → `tv_samsung` (TVHTML5 5.20260707, istemci 7) →
  `visionos` (VISIONOS 1.02, istemci 101) → `mweb` (2)**. `android_vr`, `ios` ve `tv`
  kaldırıldı — 2026-12-16 ölçümü: `android_vr` GVS PO token ister (token yoksa formatlar
  403), `ios` hiçbir format vermez, `tv` 7.20260707 UNPLAYABLE. `mweb` de token ister; yalnız
  **son çare** olarak durur (işe yaramazsa maliyeti bir ret isteğidir).
- `tv_samsung` doğrudan adresli `adaptiveFormats` verir (avc1/vp9/av01; `signatureCipher`
  `url=` üzerindeki `n` çözülür) → normal DASH çifti gibi (`DashManifests.adaptiveStream/of`).
  `visionos` yalnız HLS verir. Aynı yanıtta HLS varsa HLS kazanır.
- Ölçüm: 4 normal videonun 3'ünde tam VP9/AV1 merdiveni; `j6F-bXTR2K0` gated kaldı
  (`web_embedded` kazanıyor). Yanıtta `Cookie: SOCS=CAI` (misafir onayı) taşınır; player JS
  önbellek anahtarı `<playerId>-<varyant>`.
- İlk istek bazen 403 verip 3–12 sn sonra 206 dönebiliyor (ısınma) → ADR-0016 ek.
- İstemci tablosu `WebEmbeddedPlayer.EXTRA_CLIENTS` — bakım yüzeyi (`AGENTS.md`).
