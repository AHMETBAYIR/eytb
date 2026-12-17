# İki aşamalı hızlı başlangıç: en hızlı kodekle başla, tercih edilene geç

## Bağlam

Ürün sahibi: "daha hızlı video açılması için AV1 ya da tercih edilen yöntemi beklerken en
hızlı açılan codec veya yöntem" — video **hemen** başlamalı; tercih edilen kodek (AV1 → VP9 →
H.264, ADR-0035) hazır olunca devralmalı. Önceki yaklaşım (ADR-0026 ek) yalnız yedek HLS
yolunda `Otomatik` (ABR) satırını varsayılan yapıyordu; normal DASH yolunda ve SABR token
bekleyişinde bir şey değiştirmiyordu.

## Karar

**"Önce hızlı aç"** anahtarı (`ParentStore.KEY_PREFER_AUTO_QUALITY`, o gün varsayılan **kapalı**;
2026-12-17 ekiyle **açık** — aşağıya bak; oynatıcı ayarları → Oynatma) artık **iki aşamalı** çalışır:

1. **Hızlı aşama** (`VideoOption.FAST_START_ID = "video-fast-start"`, menüde görünmez):
   yeni oynatma (`option == null`) ve ayar açıkken `PlaybackService` önce bu kimlikle çözer.
   - `TrackSelector.pickFastStartIndex`: cihazın çözebildiği aileler içinde, sınır içinde
     **H.264 (avc1)** varsa o — donanım kod çözücü en hızlı başlar; H.264 içinde ≤480p
     (`FAST_START_MAX_HEIGHT`) en yükseği, yoksa en küçüğü; H.264 hiç yoksa sınır içi en küçük
     yükseklik. (144p VP9'un 720p avc1'den "hızlı" olduğu iddiası yok: hızlı aşama yalnız
     başlangıç içindir.)
   - Normal (birincil) yol: bu seçim doğrudan uygulanır (AV1/VP9 kod çözücü init'i beklenmez).
   - Yedek yol (`web_embedded`/`tv_samsung`): `FAST_START_ID` **token istemeyen** yolu seçer —
     HLS varyantı ya da doğrudan adaptif çift varsa SABR/token havuzu atlanır; HLS/doğrudan
     dalında aynı H.264/≤480p kuralı uygulanır. Doğrudan (tv_samsung) dalında ses izleri
     (dublaj) hızlı yolda da taşınır. Hızlı seçim kurulamazsa tercih edilen (normal) çözümleme
     hemen yapılır (tek adımlı eski yol).
2. **Tercih aşaması**: hızlı kaynak uygulandıktan hemen sonra `PlaybackService` **paralel**,
   aynı `ioExecutor`da tercih edilen kaynağı (`option = null` — kodek önceliği AV1 → VP9 →
   H.264) çözer. Sonuç gelince (`FastStartPolicy` saf kararları):
   - bekleyen geçiş aynı nesilde mi, video aynı mı, hızlı seçim hâlâ seçili mi (kullanıcı arada
     kalite seçmedi / hata yolu değiştirmedi), canlı değil mi?
   - tercih kaynağı hızlı kaynakla **aynı yol + aynı seçenekse** yeniden hazırlama yapılmaz;
   - oynatma başlayana kadar (en fazla 6 sn; `isPlaying` ya da `currentPosition > 0` başınca)
     beklenir; kullanıcı duraklattıysa / ağ yoksa geçiş iptal edilir;
   - uygulanırken **canlı konum** alınır (`applyResolution(startPositionOverrideMs=livePos)`) ve
     `playWhenReady` korunur; yeni kaynak aynı yerden devam eder. Menüdeki seçili kalite tercih
     kaynağın seçeneğine döner (`PlaybackRuntime.publishedQuality` güncellenir).
   - Tercih çözülemezse **hata kartı çıkmaz**, hızlı kaynak oynamaya devam eder (log:
     `hızlı başlangıç: tercih çözülemedi`).
3. **İptaller**: yeni hazırlama (`prepareSingle` — kullanıcı kalite seçimi dahil), `prepareQueue`,
   `stopFunnel`, `onDestroy` bekleyen geçişi temizler (`fastSwitchClear`). Canlı yayında (tek HLS
   yolu) ve kapalı ayarda eski tek adımlı yol aynen çalışır. Kuyruktaki sıradaki öğeler bu
   sürümde tek adımlıdır.
4. **Eski ABR varsayılanı kaldırıldı**: `NewPipeContentSource.preferAutoDefault` kancası ve
   "HLS master'ı varsa `video-auto` seç" davranışı kaldırıldı; `video-auto` satırı menüde
   seçilebilir durumda kalır (ADR-0026).

## Sınırlar ve sonuçlar

- Geçiş anında kısa bir tampon yenilemesi olur (yeni `MediaSource` hazırlanır) — "önce oynar,
  sonra tercih edilen kodek gelir" kabulünün bedeli. Konum sürekliliği korunur (canlı konum),
  oynatma 0'a dönmez.
- İki çözümleme maliyeti vardır: hızlı aşama + tercih aşaması aynı extractor'ı iki kez çağırır
  (ikincisi arka planda, oynatmayı beklemez; birincil yolda ekstra ~1–1,5 sn ağ; yedek yolda
  `Embedded` önbellekten gelir, SABR tokeni bu aşamada üretilir).
- Tercih aşaması SABR'ın reddettiği video + AV1 önceliği ise geçişten sonra mevcut SABR reddi
  yolu (`VideoOption.NO_SABR_ID`) devreye girer (0.12.4 davranışı aynen).
- Seçili dublaj dili: `setPreferredAudioLanguage` tercih aşamasında da geçerlidir; ancak hızlı
  aşamada yapılan açık parça override'ı yeni kaynakta tazelenmez (mevcut kalite değişimi
  davranışıyla aynı sınır).
- Testler (`FastStartPolicyTest`, `TrackSelectorTest` +2, `EmbeddedStreamsTest` +2,
  `FastStartSettingTest`): kural, seçim, yedek yol H.264/token'sız seçim, tv_samsung çoklu ses,
  servis kablolaması (iptaller, canlı konum). Cihazda açılış/geçiş ölçümü yapılmadı.

## Ek (2026-12-17): varsayılan açık + sessiz devir teslim

Ürün sahibi: *"önce hızlı aç varsayılan açık gelsin, hızlı akıştan tercih edilen codece
geçerken geçiş daha güzel yap sanki kullanıcı farketmeyecek gibi"*.

- **Varsayılan açık:** `ParentStore.preferAutoQuality()` artık yokken `true` döner
  (`prefs.getBoolean(KEY_PREFER_AUTO_QUALITY, true)`), `PlaybackRuntime.fastStartEnabled`
  ve `PlayerSettingsState.fastStartEnabled` varsayılanı `true`. Açıkça kapatmış kullanıcı
  (`false` yazılmış) kapalı kalır; anahtar adı `prefer_auto_quality` değişmedi.
- **Geçiş kararı `FastStartPolicy.handoverReadiness` (saf JVM):**
  1. Kullanıcı **duraklattıysa** (`!playWhenReady`) hemen uygula (`APPLY_PAUSED`): oynatma
     yokken kaynak değişimi ne görüntü ne ses keser; devam ettirdiğinde tercih kodek hazır olur.
  2. Oynatma hazır değil/başlamadıysa bekle; `WAIT_PLAY_TIMEOUT_MS` (6 sn) dolunca vazgeç
     (`GIVE_UP`, eski davranış).
  3. Oynuyor ve hazır: tercih çözümlemesi `PREFERRED_SETTLE_MS` (700 ms) önce olmalı (ısınma
     isteği otursun, en az bir kare görülsün) ve önde `MIN_BUFFER_AHEAD_MS` (1500 ms) tampon
     bulunmalı; ikisi de sağlanınca `APPLY_PLAYING`. Ağ yavaş diye tampon eşiği hiç dolmazsa
     bekleme tavanı dolunca yine uygula (tercih kodek hiç uygulanmasın olmaz).
- **Sessiz geçiş (arayüz + servis):**
  - `PlaybackRuntime.fastHandover` servis `applyResolution(..., fastHandover = true)` ile açılır,
    `READY`/hata/durdurma/`fastSwitchClear` ve 3 sn'lik zaman aşımıyla temizlenir.
  - `EytbPlayerScreen`: `PlayerView.setKeepContentOnPlayerReset(true)` → yeni kaynak hazırlanırken
    eski kare siyah shutter ile kesilmez (Media3 KDoc: "transitioning ... without clearing the
    view's content"); maske açıkken `playbackState` BUFFERING→READY gibi davranır, `isPlaying`
    korunur, konum/süre/tampon çubuğu sıfıra düşmez, tampon spinner'ı ve oynat/duraklat ikonu
    yakıp sönmez.
  - Uygulama canlı konumu (`livePositionMs`) korur, `playWhenReady` aynen geçer; `newPlayback=false`
    olduğundan ses/video izi seçimleri, hız, tekrar ve altyazı ayarları korunur. Log:
    `hızlı başlangıç → tercih edilen kaynak: … konum=…ms tampon=…ms bekleme=…ms karar=…`.
- **Sınır:** Tek `ExoPlayer` kaynağı değiştirdiği için sesin kısa süre sessiz kalması (yeni
  kaynağın ilk tamponu) kaçınılmaz; hedeflenen, kullanıcının bunu siyah ekran/spinner/oynat ikonu
  sıçraması olarak değil, neredeyse kesintisiz bir kalite yükselmesi olarak yaşamasıdır. Cihazda
  geçiş süresi ölçülmedi.

## Ek (2026-12-17): elle kalite/kodek değişimi de akıcı + kalite rozeti düzeltmesi

Ürün sahibi: *"kalite göstergesi sürekli 360p gösteriyo büyük ihtimalle UI bugı, kullanıcı elle
codec veya çözünürlük değiştirirkende geçiş smooth olmalı kesilme olmamalı"*.

- **Kalite rozeti (`effectiveQualityHeight`)**: `PlayerSettingsState.from` artık alt bardaki
  `effectiveQuality` için önce servisin seçtiği seçeneğin yüksekliğini (`PreparedQuality` →
  `videoOptions` + `selectedVideoOption`) kullanır; `Tracks` Format yüksekliği yalnız seçenek
  yoksa/eşleşmiyorsa (gizli hızlı kimlik, Otomatik satırı, Tracks-only kaynak) yedektir.
  Arayüz 250 ms yoklamada `player.currentTracks` ve `PlaybackRuntime.preparedQuality`'yi
  Compose durumuna tazeler; `Tracks` gecikse/360p'de kalsa bile rozet seçili 720p'yi gösterir.
  (Oynayan gerçekten 360p AV1/VP9 ise rozet dürüstçe 360p kalır — kodek önceliği ADR-0035.)
- **Elle kalite/kodek değişimi akıcı devir**: `chooseQuality` → `prepareSingle(option != null)`
  eski kaynak oynamaya devam ederken çözülür. `install`/`applyResolution` artık uygulama
  anındaki **canlı konumu** (`liveSwitchMs`) ve **o anki playWhenReady**'yi kullanır (tıklama
  anındaki konum geri sarma yapmaz; çözümleme sırasında duraklatılan video kendiliğinden
  oynamaya başlamaz). Oynatma sürüyorsa `smoothSwitch=true` ile aynı `PlaybackRuntime.fastHandover`
  maskesi + `PlayerView.setKeepContentOnPlayerReset(true)` uygulanır: eski kare korunur,
  tampon spinner'ı ve oynat/duraklat ikonu oynamaz, konum/süre çubuğu sıfıra düşmez. Log:
  `kalite geçişi: akıcı devir video=… konum=…ms playWhenReady=…`.
  Hata sonrası "Tekrar dene"/alt kalite (oynatıcı IDLE) yolu eski davranışta kalır (maske yok).

## Ek (2026-12-17): gerçek akıcı devir — hedef önbelleğe inmeden mevcut akış düşmez

Ürün sahibi: *"geçişler hala akıcı değil, geçilecek akış tamamen hazır olmadan diğer akış
düşmesin"*. Önceki maske sırasında mevcut kaynak `setMediaSource` ile hemen bırakılıyordu
(audio gap / yeniden tampon). Yeni akış:

1. **Ortak medya önbelleği (`SimpleCache`, `cacheDir/eytb-media-cache`, LRU 64 MB)**:
   `PlaybackService` tüm HTTP kaynaklarını `CacheDataSource.Factory` + `CacheDataSink` ile
   açar. Önbellek **tembel** kurulur (ilk `DataSource` isteği = yükleyici thread'i; ana
   thread'de disk açılmaz). SABR özel POST akışı bu önbelleği kullanmaz.
2. **Sessiz ikinci oynatıcı (`preloadPlayer`)**: Hedef kaynak (hızlı başlangıç tercihi ya da
   elle seçilen kalite/kodek) aynı `StreamSources` ile ikinci bir `ExoPlayer`'a verilir;
   ses odağı istemez (`handleAudioFocus=false`), sesi `0f`, kısa tamponla (2–12 sn) aktif
   konumdan başlayıp **muted oynayarak** hedefi ortak önbelleğe yazar. Mevcut oynatıcı bu
   süre boyunca hiç dokunulmadan oynamaya devam eder.
3. **Geçiş yalnız hedef hazır olunca**: `FastStartPolicy.preloadVerdict` hedef `READY` (veya
   `ENDED`) **ve** önbellekte aktif konumun önünde `PRELOAD_AHEAD_MS = 5000 ms` veri
   birikince `READY` der. `finishPreloadReady` mevcut akışı bırakır, hedefi **canlı
   konumdan** uygular; aktif oynatıcı veriyi ağdan değil önbellekten okur; maske eski
   kareyi korur. Hata/zaman aşımı (30 sn): hızlı başlangıçta **mevcut akış kalır**; elle
   seçimde seçilen kalite doğrudan akıcı maskeyle uygulanır (SABR gibi ön-yüklenemeyen
   hedefler bu doğrudan yoldan geçer).
4. **Elle kalite/kodek değişimi**: `prepareSingle(option != null)` aynı ön-yükleme yolunu
   kullanır (mod `MANUAL_QUALITY`); eski kalite yeni kalite önbelleğe inene kadar oynar.
   Uygulama anındaki canlı konum ve o anki `playWhenReady` kullanılır.
5. İptaller: yeni hazırlama (`fastSwitchClear`), kuyruk, `stopFunnel`, `onDestroy`, hata;
   `cancelPreloadOnly` sessiz oynatıcıyı durdurur, `onDestroy` preload oynatıcısını ve
   önbelleği bırakır. Log: `ön-yükleme başladı: …`, `akıcı geçiş: hedef hazır … önTampon=…ms`,
   hata: `hedef ön-yüklenemedi (…) — mevcut akış kalıyor` / `ön-yükleme başarısız … doğrudan`.
- **Testler**: `FastStartPolicyTest` preload karar tablosu + servis kablolaması (önbellek,
  sessiz oynatıcı, `finishPreloadReady` öncesi mevcut akışın korunması). Cihazda ölçülmedi.

## Ek (2026-12-17): SABR zaman tabanlı seek (kalite değişimi/uzak konum)

Cihaz ölçümü (0.12.16): SABR yedekli video 267. saniyeden devam ederken başka SABR kalitesine
geçiş, `SabrStreamReader.open(position)` bayt atlaması yüzünden 38 MB indiriyordu (30+ sn;
elle kalite değişimi kullanılamaz hale geliyordu). Çözüm Flow'un yaklaşımı:

- `SabrSeekPosition` (Flow GPL-3 uyarlaması): Matroska extractor `Seekable` sarmalayıcısıyla
  sahte seek konumu (`SEEK_FLAG + timeMs << 32`) üretir; `FLAG_DISABLE_SEEK_FOR_CUES` ile
  cues aramasını kapatır.
- `SabrDataSource.open`: sahte konumdan hedef ms'yi çözer; `SabrStreamReader.open(startTimeMs=hedef)`
  ilk UMP isteğini `playerTimeMs=hedef` (ve `mediaStartTimeMs=hedef`) yapar — sunucu medyayı
  o andan verir. Sahte olmayan konumda eski bayt atlama yalnız yedek kalır.
- `StreamSources.sabrVod`: video/ses kaynakları bu extractors ile kurulur; SABR ön-yüklenmez
  (ortak HTTP önbelleği yok; `startPreload` SABR'da false döner) ve geçiş doğrudan akıcı maske
  yolundan (`fastHandover`) yapılır. Böylece elle kalite/kodek değişimi ve uzak konuma sıçrama
  tek UMP isteği gecikmesine iner.
- `SabrByteCache` denemesi (0.12.16 test build) geri alındı: SABR zaman-seek ile bayt önbelleği
  gereksiz; önbellek yalnız HTTP (`SimpleCache`) hedeflerinde.

## Ek (2026-12-17): SABR zaman-seek — devam açılışı düzeltmesi (0.12.18)

0.12.17'de cihazda "Kaynağa ulaşılamadı" hatası bildirildi. İnceleme: ExoPlayer aynı
`DataSource` nesnesini akış ortasında kapatıp **devam açılışıyla** yeniden kullanabiliyor
(MP4 `RESULT_SEEK`); `SabrDataSource.close()` okuyucuyu kapatıp `open()` yeni okuyucuyu baştan
başlatıyordu, bu da akışı bozuyordu. Flow'un paylaşılan tamponu gibi davranacak şekilde:
- `open(dataSpec)`: yalnız **yeni bir sahte seek konumu** (tam `SEEK_FLAG+time<<32`) geldiğinde
  okuyucu yeniden kurulur; aynı hedef ya da hedef dışı devam açılışında **mevcut okuyucu
  sürdürülür** (konum yoksayılır, `close()` okuyucuyu kapatmaz).
- Böylece MP4 `RESULT_SEEK` ve Matroska devam açılışları akışı başa sarmaz; hedef zaman
  değişince yeni `playerTimeMs=hedef` isteği başlar. Telefon kilitli olduğu için 0.12.18
  cihazda uçtan uca doğrulanamadı; derleme telefona kuruldu.

## Ek (2026-12-17): SABR zaman-seek — MP4 extractor seek konumu (0.12.19)

0.12.18'de MP4 SABR (AV1 itag 398) akışında hâlâ "Kaynağa ulaşılamadı" görüldü. Neden:
`SabrSeekPosition.Seekable.seek` sahte dev konumu `Mp4Extractor.seek`'e iletiyordu; Mp4Extractor
`position != 0` dalında parser durumunu (atom başlığı okuma) sıfırlamıyor, yeni yanıtla gelen
başlatma segmenti (ftyp/moov) yanlış durumda ayrıştırılıyordu. `seekPositionFor(position)`
sahte (zaman-kodlu) konumda extractor'a **0** verir — Mp4Extractor baştan atom okumaya döner,
Matroska zaten konumu yok sayar. Normal bayt konumları değişmez.

## Ek (2026-12-17): hızlı başlangıçta SABR hedefi doğrudan uygulanmaz (0.12.20)

Cihaz logu (`mTgcoYilT60`, 0.12.19): hızlı HLS 480p 1 sn oynuyor; tercih SABR AV1 720p
"doğrudan" uygulanınca yeni SABR isteği yanıtı beklenirken oynatma duruyordu ("açılıyor,
oynamaya başlayınca donuyor"). SABR özel POST akışı ortak `SimpleCache`'e ön-yüklenemediği
için hızlı akışı bırakıp doğrudan SABR'a geçmek her seferinde görünür bir duraklama yaratır.

- `FastStartPolicy.preloadableAlternative`: tercih edilen SABR seçeneğiyle aynı yükseklikte
  H.264 (`avc1`) seçeneği varsa onu döndürür. `onPreferredAfterFast` SABR tercihinde bu
  alternatifi IO'da çözer (`onPreferredAlternativeAfterFast`) ve normal ön-yükleme yolundan
  (`SimpleCache` + sessiz ikinci oynatıcı) geçirir; alternatif yoksa/çözülemezse **hızlı akış
  kesintisiz kalır**. Hızlı başlangıçta SABR'a doğrudan geçiş yoktur.
- Elle kalite/kodek seçiminde kullanıcı SABR satırını seçerse SABR doğrudan (zaman-seek
  düzeltmesiyle) uygulanır; bu yol kullanıcı seçimi olduğu için değişmedi.
