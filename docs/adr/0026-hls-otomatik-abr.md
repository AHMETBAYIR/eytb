# HLS "Otomatik" (ABR) kalite satırı

## Bağlam

Yedek HLS yolunda (web_embedded, ADR-0015) varyant başına tek playlist sunuluyordu; menüde
yalnız sabit yükseklikler (720p/360p/144p) vardı, Media3 uyarlanabilir bit hızı (ABR)
kullanılamıyordu.

## Karar

- `VideoOption.AUTO_ID = "video-auto"`: master playlist (`hlsMasterUrl`) varsa ve birden çok
  varyant bulunuyorsa menünün **başına** eklenir (`height = 0`; menü etiketi `Otomatik`,
  `PlayerSettingsState.qualityRowsOf`). Varsayılan seçim değişmez (en yüksek uygun varyant).
- Otomatik seçildiğinde (`streams(video, "video-auto")`): tüm varyant playlist'lerinin segment
  `n` değerleri çözülür (bir kez, `checkedPlaylists` + paylaşılan `nsig`), `hlsUrl = master`
  (zaten n'si çözülmüş), `selectedVideoOption = video-auto`, `hlsMaxHeight = videoHeightCap()`.
- Tavan (`hlsMaxHeight`, veri tasarrufunda 480p) `NsigRewriteDataSource.Factory` → veri
  kaynağında uygulanır: master playlist metni `NsigUrls.filterMasterByHeight(text, maxHeight)`
  ile süzülür — `RESOLUTION` yüksekliği tavanı aşan `#EXT-X-STREAM-INF` satırı ve ardındaki URI
  atılır (çözünürlüksüz satır korunur). Böylece Media3 ABR yalnız izinli varyantlar arasında
  seçer.

## Test / ölçüm

- `NsigUrlsTest`: 720p satırı+adresi atılır, 360p/144p kalır; tavan ≤0 ve çözünürlüksüz satır
  korunur.
- `EmbeddedStreamsTest`: master varken menü `video-auto, video-93, video-91` (tavan 480);
  varsayılan `video-93`; `video-auto` → `selectedVideoOption=video-auto`, `hlsUrl == master`,
  `hlsMaxHeight == 480`, `SOLVED_SEG` eşlemede.
- Cihaz (debug, `op tracks j6F-bXTR2K0`): `options=4` — `video-auto(0), video-300(720),
  video-93(360), video-91(144)`, varsayılan `selected=video-300`; `--es option video-auto` →
  `selected=video-auto`.

## Ek (2026-12-17): "Önce hızlı aç" tercihi — Otomatik (ABR) varsayılan olabilir

Ürün sahibi: "video önce oynasın, sonra tercih edilen kodek gelsin". Tam otomatik yükseltme
tek-temsilli DASH yolunda mümkün değil; yedek HLS yolunda ise master ABR zaten var. Bu yüzden
varsayılanı değiştirmek yerine **ayarlarda anahtar** (`PlayerSettingsMainPage` → "Önce hızlı aç
(Otomatik kalite)"):
- Tercih `ParentStore.KEY_PREFER_AUTO_QUALITY` (`prefer_auto_quality`, varsayılan **kapalı**).
- Açıkken `NewPipeContentSource` (`preferAutoDefault`) HLS master + >1 varyant yanıtında
  seçim yapılmamışsa `effectiveOption = VideoOption.AUTO_ID` yapar: düşük bit hızıyla hemen
  başlar, bant genişliğine göre yükselir; kodek öncelikli ortak havuz (SABR/VP9 dahil) atlanır,
  token üretilmez. Açık seçim (menüden seçilen kalite) her zaman kazanır.
- Kapalıyken davranış değişmez (ADR-0035 + bu ADR). Test: `EmbeddedStreamsTest`
  ("once hizli ac aciksa..."), `PreferAutoQualityTest`.

## Ek (2026-12-17): ABR varsayılanı kaldırıldı — "Önce hızlı aç" artık iki aşamalı

Bir gün önce eklenen `preferAutoDefault` kancası ("master varsa varsayılan `video-auto`")
**kaldırıldı**; aynı ayar anahtarı artık **iki aşamalı hızlı başlangıç** için kullanılıyor
(`VideoOption.FAST_START_ID`, H.264/≤480p ya da token'sız HLS ile başla, tercih edilen
kodek/kaynağa geç). Ayrıntı ve gerekçe: **ADR-0038**. `video-auto` satırı menüde seçilebilir
olarak durur; varsayılan kodek öncelikli havuzdur (ADR-0035).
