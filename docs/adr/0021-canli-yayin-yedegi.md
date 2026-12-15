# Canlı yayın yedeği (`web_embedded` → `isLive`)

## Bağlam

ADR-0015/0017 yedeği yalnız kayıt (VOD) içindi: `isLive = false`. Oysa `web_embedded` player
yanıtı canlı yayın için de akış verebilir: `playabilityStatus.liveStreamability` (ya da
`videoDetails.isLive = true`) ve `streamingData.hlsManifestUrl` (canlı master HLS).

## Karar

- `WebEmbeddedPlayer.parseResponse`: yanıt canlıysa `Parsed.isLive = true` ve `hlsMasterUrl`
  (n çözülmüş master manifest) taşınır; `Embedded.isLive` / `Embedded.hlsMasterUrl`.
  Canlı yanıtta progresif format olmayabilir — akış `hlsManifestUrl` ile de kullanılabilir
  (`progressiveUrl == null && variants.isEmpty() && hlsMasterUrl == null` değilse yedek döner).
- `NewPipeContentSource.buildEmbeddedStreams`: `e.isLive` ise **normal canlı yolu** işletilir:
  `isLive = true`, `liveHlsUrl = hlsMasterUrl ?: ilk varyant`, `videoOptions` boş,
  `selectedVideoOption = null`, `downloadOptions` boş (normal canlıdaki sözleşme),
  `hlsNsig = e.nsig` (canlı playlist/parça adreslerinin `n` değerleri okuma sırasında yazılır),
  altyazı `e.subtitles`.
- `StreamSources.hls`: `hlsNsig` doluysa canlı HLS de `NsigRewriteDataSource` ile sarılır
  (canlı yedeği de `n` gerektirir). Eski canlı yol (extractor HLS) `hlsNsig` boş olduğundan
  davranışı değişmez.

## Consequences

- Testler: `WebEmbeddedPlayerTest` (canlı yanıt → `isLive`, `hlsMasterUrl` n çözülmüş,
  varyantlar, `progressiveUrl == null`), `EmbeddedStreamsTest` (canlı yedek → `isLive`,
  `liveHlsUrl == master`, kalite/indirme yok, `hlsNsig` taşınır, altyazı taşınır).
  `:data-extractor:test` 101/0.
- Cihaz kanıtı: canlı yayın örneği oturumda yoktu; davranış birim testli. Normal VOD yedekleri
  (Murat videosu, HLS) regresyonsuz — aynı `parseResponse` yolu.
- ADR-0020 (altyazı) ile aynı `parseResponse`/`Embedded` alanları kullanılır.
