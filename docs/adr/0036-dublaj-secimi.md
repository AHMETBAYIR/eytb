# Dublaj seçimi (ses izleri)

## Bağlam

YouTube bazı videoları çok dilli yayınlıyor: sesin özgün hâli + başka dillerde dublajlar.
Extractor (`NewPipeExtractor v0.27.1`) bunları `StreamInfo.audioStreams` içinde **ayrı ses
akışları** olarak veriyor — ölçüm (2026-12-16, `6C-xmYnZ_Rc`): 23 dil × 5 itag = 115 akış;
her akış `audioTrackId` (`tr.3`, `en.4`), `audioLocale`, `audioTrackName` (`Turkish`,
`English original`), `audioTrackType` (`ORIGINAL`/`DUBBED`/`DESCRIPTIVE`/`SECONDARY`) taşıyor.
Dublajsız videoda tek grup vardır (`audioTrackId` yok).

Önceden biz tek ses akışı seçiyorduk (`TrackSelector.pickAudioIndex`: AAC önce, en yüksek bit
hızı). Dublajlı videoda tüm diller aynı bit hızında olduğundan bu kural listedeki **ilk**
dili seçiyordu (ölçüm: Arapça `ar`), kullanıcı ne özgün sese ne başka dublaja geçebiliyordu;
ayarlardaki ses sayfası (birden çok iz yoksa gizli) hiç görünmüyordu.

## Karar

- **Gruplama** (`:data-extractor/AudioTrackSelection`): akışlar `audioTrackId`'ye göre
  izlere gruplanır (kimlik yoksa dil kodu, o da yoksa tek "default" grup). Sıra: **özgün iz
  (`ORIGINAL`) her zaman ilk sırada**, kalan dublajlar dil koduna göre alfabetik.
- **Varsayılan iz özgündür.** Ses seçimi, indirme ve `audioDashManifest` özgün izin en iyi
  formatıdır (`pickAudioIndex` grup içinde çalışır; mevcut AAC/bit hızı kuralı korunur).
  `pickAudioIndex` artık tüm dillerin karışık listesi üzerinde değil, izin kendi üyelerinde.
- **Her iz kendi DASH manifestiyle taşınır**: `VideoStreams.audioTracks` (`AudioTrackStreams`:
  `track`, `dashManifest`, `language`, `name`, `kind`, `audioTrackId`, `isAutoDubbed`).
  Manifestler extractor'ın üreticisiyle (`DashManifests.of`, tek `Representation`) üretilir;
  `AdaptationSet@lang` **tam BCP-47** koduyla yazılır (`zh-Hans`/`zh-Hant`; extractor bu alt
  etiketi kaybediyordu — `DashManifests.withLanguage`). DASH `<Role>` türü taşır
  (`ORIGINAL`→`main`, `DUBBED`→`dub`, `DESCRIPTIVE`→`description`).
- **Oynatıcı** (`:playback/StreamSources.dash`): `MergingMediaSource` videoyu ve **tüm ses
  izlerinin** manifestlerini birleştirir (`dashAudioManifestTexts`; `audioTracks` boşsa eski
  tek-ses yolu). Media3 seçilmeyen ses izlerini yüklemez. Varsayılan seçim: Media3
  `DefaultTrackSelector` `ROLE_FLAG_MAIN`'i dublajden üstün tutar (`AudioTrackInfo.compareTo`)
  → özgün dil açılır. Kullanıcı seçtiğinde mevcut `PlayerAudioChoice` akışı `TrackSelectionOverride`
  + `setPreferredAudioLanguage` yazar; dil tercihi yeniden hazırlamaya dayanır.
- **Ayarlar** (`:app`): "Ses Ayarları" bölümünde **"Dublaj"** satırı (yalnız >1 ses izi
  varsa görünür; trailing "Türkçe (Dublaj)"), sayfa başlığı "Dublaj". Etiketler `Tracks`'ten
  türetilir: dil kodu → Türkçe dil adı (`Locale`, betik varsa parantezle), tür `Role`'dan
  ("Orijinal"/"Dublaj"/"Betimleme"/"Alternatif"). Dil/etiket yoksa "Ses Parçası N".
- **Kapsam/sınır**: ek izler yalnız PROGRESSIVE (normal DASH) yolunda kurulur; `web_embedded`
  yedeği (HLS/SABR), OTF ve DVR yollarında tek ses izi vardır (dublaj menüsü çıkmaz).
  İndirmeler varsayılan (özgün) sesi kullanır; dublajlı indirme seçimi yoktur. `isAutoDubbed`
  bayrağı taşınır ama UI'da işaretlenmez. HLS embedded master'ı kendi ses renditions
  veriyorsa Media3 bunları yine de `Tracks`'e koyar.

## Sınırlar ve sonuçlar

- `AudioTrackSelectionTest` (gruplama, özgün ilk, tek iz, otomatik/betimleme), `AudioTrackLabelsTest`
  (etiket üretimi), `DashManifestsLanguageTest` (`lang` yazımı), `DashAudioTracksTest` (manifest
  listesi + kaynak düzeyi merge bekçisi). Gerçek video probu (JVM, `NewPipeContentSource`):
  `6C-xmYnZ_Rc` → 23 iz, ilk `en` `role=main`, `tr` `role=dub`, `zh-Hans/zh-Hant` ayrı;
  `dQw4w9WgXcQ` → 0 ek iz (eski davranış).
- Cihazda ses seçimi (`Tracks` üzerinden) uçtan uca sınanmadı; allowlist'te dublajlı video
  yoksa "Dublaj" satırı görünmez.
- Yeni YouTube değişikliklerine açık nokta: extractor `audioTrack` alanlarını (`audioTrackId`,
  `audioTrackType`, `isAutoDubbed`) boşaltırsa gruplama tek gruba düşer → davranış dublajsız
  videolarla aynı olur (sessiz bozulma değil, özellik kaybı).

## Ek (2026-12-17): yedek videoda dublaj — `web_embedded` çoklu ses izi verirse `tv_samsung`

Kullanıcı bildirimi: "dublaj seçme ayarlarda yok" (Türkçe video `K-AO_1Z-pPI`, tonguç 6MAT8).
Ölçüm: videonun iki ses izi var — `tr.4` "Turkish original" (özgün) + `en-US.10` "English (US)"
(otomatik dublaj). Ama upstream extractor (`v0.27.1`, VISIONOS) bu videoda `UNPLAYABLE`
döndüğü için uygulama **yedek yola** (`web_embedded`) düşüyordu; yedek yanıtın ses formatları
URL'siz/SABR olduğundan `audioTracks` kurulamıyor, tek ses (Türkçe) oynatılıyordu.

- `SabrFormatInfo` (`SabrConfig`): `audioTrack` nesnesi (`id`, `displayName`, `isAutoDubbed`) ve
  `xtags` (`acont`: original/dubbed/descriptive/secondary — küçük protobuf okuyucu
  `AudioTrackMeta`) ayrıştırılır → `audioTrackId`, `audioTrackName`, `audioKind`, `isAutoDubbed`,
  `language` (id öneki, "tr"/"en-US").
- `WebEmbeddedPlayer.fetch`: `web_embedded` yanıtı **birden çok ses izi** taşıyorsa (`audioTrackCount
  > 1`) ek olarak `tv_samsung` istemcisi denenir; `tv_samsung` doğrudan adresli (`url`) ses
  formatlarıyla >1 iz verirse **o yanıt kullanılır** (dublaj için şart — URL'li DASH). Vermezse
  eski davranış (`web_embedded` sonucu) korunur. Bucket yalnız çoklu-iz durumunda devreye girer;
  gated/tek izli yedek videolarda değişiklik yok.
- `NewPipeContentSource.buildEmbeddedStreams` doğrudan (tv_samsung) dalı: `directAudios`
  `AudioTrackSelection` ile izlere gruplanır (özgün ilk); varsayılan ses özgün izin en iyi
  formatıdır; her iz `DashManifests.of(adaptiveStream, languageTag=…)` ile tek-`Representation`
  manifesti olarak `VideoStreams.audioTracks`'e girer. `DashManifests.adaptiveItag` `audioTrack`
  türünü `<Role>`a yazar (`ORIGINAL`→main, `DUBBED`→dub, `DESCRIPTIVE`→description, `SECONDARY`→
  alternate), `lang` tam BCP-47 koduyla yazılır (`en-US`).
- Sonuç (JVM, gerçek ağ): `K-AO_1Z-pPI` → `tv_samsung`, 2 iz (`tr` main, `en-US` dub; video-398
  AV1 doğrudan), oynatıcı ayarlarında **Dublaj** satırı çıkar. `6C-xmYnZ_Rc` (birincil yol) 23 iz
  aynen. Testler: `AudioTrackMetaTest`, `AudioTrackFormatTest`, `EmbeddedStreamsTest` (tv_samsung
  çoklu iz), `WebEmbeddedPlayerTest` (çoklu iz → tv_samsung tercihi).
- Sınır: yedek videonun dublajları **yalnız `tv_samsung` başarılıysa** görünür; `tv_samsung`
  LOGIN_REQUIRED/başarısızsa web_embedded HLS/SABR'ın tek sesi kalır. SABR'ın çoklu ses izi
  (StreamerContext) desteklenmedi.
