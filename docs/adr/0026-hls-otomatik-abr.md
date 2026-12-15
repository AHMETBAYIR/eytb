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
