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
