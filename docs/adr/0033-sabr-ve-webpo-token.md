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

## 0.9.1 düzeltmeleri (denetimden)

- **Token yoksa SABR seçeneği sunulmaz.** Tokensız SABR 60. saniyede kesildiği için menüdeki
  "360p VP9" satırı kullanıcıya "bir dakika sonra donan" bir kalite olarak görünüyordu. Artık
  `poToken == null` iken (sağlayıcı yok/hata/null/visitorData yok) satır hiç çıkmaz; token önbellekli
  yolda `CachedEmbedded.poToken`'da bir kez üretilir. Açıkça `video-243` istenirse HLS'ye düşer.
  *(0.10.1'de değişti: satır her zaman listelenir, token seçim anında üretilir — bkz. aşağıdaki*
  *"Ek (2026-12-16)".)*
- **Canary SABR protokolü ölçer** (8. adım): `t0:http=200,media>0,status∈{1,2}` ve tokensız sınır
  `t60:status=3,media=0`. Sınır kayarsa `sınır=değişti` notu (hata değil) — token gerekliliği yeniden
  değerlenir. Canary'nin 7b adımındaki "Otomatik" (height=0) yanlış kırmızılığı da giderildi.
- **Token ömrü sunucudan**: `GenerateIT` → `estimatedTtlSecs` (ölçülen 43 200 sn = 12 sa; üst sınır
  24 sa); alan yoksa 30 dk öntanımlı. Önceden sabit 30 dk → her yarım saatte gereksiz ana sayfa + WebView.
- **Kanıt op'ları (yalnız debug köprüsü)**: `op po --es video <id>` (token var/yok, uzunluk, süre;
  token yazılmaz) ve `op tracks` çıktısında `sabr{…}` alanı. `BridgeOpsReleaseTest` `"po"` op'unun
  release'te olmadığını bekler.
- **Tarihçe notu**: `8ed08bd` commit mesajı "token bağlaması 11 karakterlik visitor ID'ye bağlanır"
  der; nihai davranış (`9e21811`) sayfa akışında `CONTENT` (videoId) bağlamalıdır — jnn yedeğinde
  11 karakterlik ziyaretçi kimliği kullanılır. Doğru kayıt bu ADR'dir.

## Sınırlar

SABR yalnız `web_embedded` yedeğinde (normal videolar extractor DASH/HLS yolu). Satırlar yanıtın
URL'siz `adaptiveFormats` kayıtlarından listelenir; token **seçim anında** üretilir (aşağıdaki "Ek").
Token ömrü sunucudan (`estimatedTtlSecs`); BotGuard/requestKey değişimi sessizce null token'a düşer:
SABR'lı seçim o zaman SABR dışı en iyi adaya düşer (HLS/direct ya da progressive). HLS playlist'lerindeki
`n` değerleri okuma sırasında çözülür (`:playback/NsigRewriteDataSource`; `covered()` çift çözmeyi
engeller). Canary SABR protokolünü tokensız ölçer; attested akış yalnız cihazda kanıtlı.

## Ek (2026-12-16): tembel token ve kodek öncelikli varsayılan

- **Satır her zaman listelenir** (0.10.1, `5dbe47a`): SABR seçenekleri (`video-<itag>`) yanıtın
  URL'siz `adaptiveFormats` kayıtlarından menüye girer; token **seçim anında** üretilir. Gerekçe:
  ilk çözümleme token maliyetini (ana sayfa + WebView; ölçülen 0,5–1,5 sn) ödüyordu. 0.9.1'in
  "token yoksa satır hiç çıkmaz" kuralı yürürlükten kalktı.
- **Varsayılan seçim SABR olabilir** (0.12.0, `a09b4b0`; ADR-0035): HLS varyantları, `tv_samsung`
  doğrudan formatları ve SABR formatları tek havuzda kodek öncelikli yarışır; SABR kazanırsa
  token o anda üretilir (`EmbeddedStreamsTest`: "varsayılan SABR seçimi için token üretilmeli").
  Ürün sahibi 16 Aralık denetiminde bu davranışı onayladı: eşit kodek/yükseklikte HLS'e geçilmedi.
- **Token yoksa/üretilemezse** o seçim SABR dışı en iyi adaya düşer (HLS/direct, yoksa
  progressive); satır menüden kaymaz, oynatma "bir dakika sonra donan" akışa bağlanmaz.
- `AGENTS.md` (WebPO bakım maddesi) ve `tools/README.md` (köprü kanıtı) aynı gün doğrultuldu.

## Ek (2026-12-16, akşam): SABR reddi — bazı videolarda sunucu hiç medya vermiyor

**Ölçüm** (cihaz logu + JVM'de gerçek kod yoluyla yeniden üretim; video `OK9-Q8P6s-s`, "video
oynatılmıyor"): varsayılan seçim SABR AV1 (`video-398`) oldu; sunucu **22 itag'ın hiçbiri** için
medya göndermedi — her yanıt yalnız `SABR_CONTEXT_UPDATE` (57) + `SNACKBAR_MESSAGE` (67, `08 01`)
+ `NEXT_REQUEST_POLICY` (35, **alan 7 boş**: `3a 00`). Kontrol: SABR'in çalıştığı videoda
(`j6F-bXTR2K0`) 6/6 itag medya verdi. Token'dan bağımsız (cihazda token'lı yanıt aynı).

**Eski davranış (kusurlar):**
1. `SabrClient` boş playback çerezini çerez saydı → okuyucu "ilerleme" sanıp ikinci isteği attı,
   sonra sessizce EOF → ExoPlayer boş veriyi konteyner saydı (`ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`).
2. Progressive yedeği son sağlam kareyi (`lastGoodFrame`) istiyor; hata 0. saniyede olduğu için
   kare yoktu → yedek uygulanmadı → hata kartı. "Tekrar dene" yine SABR'i seçti → çıkmaz.

**Karar:**
- `SabrClient`: boş çerez = çerez yok. `SabrStreamReader`: bu itag'ten **hiç medya sunulmadan**
  ilerleme durursa `IOException` (`sabr: empty media response` / `sabr: no media`), sessiz EOF değil.
- `PlaybackService.onPlayerError` sırası: ısınma tekrarı → **SABR reddi** → URL yenileme (ADR-0016)
  → progressive yedeği (ADR-0017) → kart. SABR reddinde karar `SabrFailurePolicy` (saf): yol
  `SABR_VOD`, hata okuyucunun (`sabr: …`), canlı değil, nesil başına bir kez. Aynı video **kapıdan**
  `VideoOption.NO_SABR_ID` ile yeniden çözümlenir → kaynak aynı yanıtın HLS/doğrudan adaylarından
  en iyisini seçer (360p yedeğinden iyi). Bu, "attestation → progressive" notunun yerine geçer.
- `ContentSource.noteStreamFailure(video, "sabr")` (kapıdan geçer, karar değildir): kaynak
  (`NewPipeContentSource`) reddi **30 dk** hatırlar — o videoda SABR satırları menüye girmez,
  token üretilmez, varsayılan doğrudan HLS/doğrudan olur. Ömür dolunca SABR bir kez daha denenir.

**Sınır:** red oynatma anında öğrenilir; ilk açılış bir kez token maliyetini öder (~0,5–1,5 sn) ve
SABR satırları o ilk açılışta menüde görünür. Testler: `SabrStreamReaderTest` (+2), `SabrEmptyCookieTest`,
`EmbeddedStreamsTest`, `GatedContentSourceTest`, `SabrFailurePolicyTest` (3).
