# SABR (VP9/Opus) yedeği + WebPO/BotGuard token

## Bağlam

`web_embedded` yedeğinin `adaptiveFormats` kayıtları (vp9 itag 243, opus itag 251, avc1 136/298/…) doğrudan
URL taşımıyor; yalnız `streamingData.serverAbrStreamingUrl` + `playerConfig…videoPlaybackUstreamerConfig`
ile **SABR** (UMP/protobuf) üzerinden çekilebiliyor. HLS master'ı yalnız avc1 veriyordu. Ölçüm (POC):
tokensiz SABR ilk 60 s medya veriyor (`StreamProtectionStatus=2`), `playerTimeMs>=60000`'de `status=3`
(attestation required) + 0 medya. `jnn-pa Waa/Create` token'ı da pending kalıyor; attested token
YouTube ana sayfası BotGuard challenge'ından (`ytcfg`/`EVENT_ID`/`window.ytAtN`) üretiliyor.

## Karar

- **`:data-extractor`**: `SabrUmp.kt` (özel non-LEB128 UMP varint'i, parça kimlikleri: MEDIA_HEADER=20,
  MEDIA=21, MEDIA_END=22, NEXT_REQUEST_POLICY=35, FORMAT_INITIALIZATION_METADATA=42, SABR_REDIRECT=43,
  SABR_ERROR=44, STREAM_PROTECTION_STATUS=58), `SabrProto.kt` (minimal protobuf codec; alan haritası
  googlevideo 5.2.0 + `references/flow` SABR sınıflarından), `SabrClient.kt` (POST `application/octet-stream`,
  yanıt → `SabrResponse`), `SabrStreamReader.kt` (init + cluster akışı, cookie/selectedFormatIds takibi,
  headerId→itag eşlemesi, redirect, status=3 → `IOException("sabr: attestation required")`),
  `SabrConfig.kt`, `PoTokenProvider` seam'i; `WebEmbeddedPlayer.Embedded` `visitorData` + SABR alanları;
  `NewPipeContentSource` kalite menüsüne SABR seçeneği (`video-243` vp9 / `video-251` opus; etiket
  çakışmasında `360p VP9`).
- **`:gate`**: saf `SabrStreams` + `VideoStreams.sabr` (`poToken` alanı dahil).
- **`:playback`**: `SourcePath.SABR_VOD`, `SabrDataSource` (Media3 `DataSource`, `MatroskaExtractor` ile
  WebM), `StreamSources` video+audio `MergingMediaSource` + altyazı; status=3/hata → bir kez progressive
  yedeğine düşüş.
- **`:app`**: `WebPoTokenProvider` — Flow `PageBootstrap`/`PagePoToken` akışı: ana sayfa GET (WebView UA +
  statik `PREF` çerezi; çerez saklanmaz) → `INNERTUBE_CONTEXT`/`EVENT_ID`/BotGuard challenge → WebView
  `interpreterJavascript` + `window.yt.config_.EVENT_ID` → `jnn-pa Waa/GenerateIT` → `CONTENT` bağlamalı
  (`videoId`) token (120 karakter) → `SabrStreams.poToken` → `StreamerContext.poToken` alan 2. Yedek: eski
  `Waa/Create` jnn akışı + bellek önbelleği (30 dk pozitif / 1 dk negatif); başarısızlıkta tokensiz 60 s
  davranışına sessiz düşüş.
- **Cihaz kanıtı (0.9.0, release)**: `kaynak hazır … path=SABR_VOD itag video=243 ses=251 res=640x360
  codec=vp9 selected=video-243`; `EytbPo page token hazır binding=CONTENT uzunluk=120`;
  `EytbSabr req=13 t=256000 … status=1 media=9`; `state=3 position=229994`, `media_session PLAYING(3)`.

## Bakım yüzeyleri (AGENTS.md'de kayıtlı)

1. **SABR/UMP + protobuf alan haritası** (`SabrUmp/SabrProto/SabrClient/SabrConfig/SabrStreamReader`,
   `SabrDataSource`, `SabrStreams`): kaynak `googlevideo` npm (proto) + `references/flow` + `references/youtubei-js`
   SABR örneği. Belirti: `SABR_ERROR`, media=0, status=3. Birim testler + cihaz kanıtı bekçi; **canary'de SABR
   ağ kontrolü henüz yok** (eklenmeli).
2. **WebPO/BotGuard token akışı** (`PageBootstrap.kt`, `WebPoTokenProvider.kt`, `WebViewPoEvaluator.kt`):
   ana sayfa challenge yapısı (`ytcfg`/`EVENT_ID`/`ytAtN`), `jnn-pa` WAA `/Create` + `/GenerateIT`
   endpoint'leri + `requestKey` (`O43z0dpjhgX20SCx4KAo`) + API anahtarı + VM sözleşmesi (`webPoSignalOutput`),
   `CONTENT` binding. Değişince token null'a düşer → SABR 60 s'de `attestation required`; log `EytbPo`/`EytbSabr`.
3. **`docs/ATTRIBUTION.md`**: Flow SABR alan haritası + bgutils/googlevideo referans notları.

## Sınırlar

SABR yalnız `web_embedded` yedeğinde (normal videolar extractor DASH/HLS yolu), opt-in (“360p VP9”); varsayılan
HLS avc1 720p/360p/144p değişmedi. HLS varyant/segment playlist'lerinin `n` yeniden yazımı yok. Token TTL
30 dk sabit (GenerateIT `estimatedTtlSecs` yok sayılıyor); BotGuard/requestKey değişimi sessizce 60 s moduna
düşer.
