# İki aşamalı hızlı başlangıç: en hızlı kodekle başla, tercih edilene geç

## Bağlam

Ürün sahibi: "daha hızlı video açılması için AV1 ya da tercih edilen yöntemi beklerken en
hızlı açılan codec veya yöntem" — video **hemen** başlamalı; tercih edilen kodek (AV1 → VP9 →
H.264, ADR-0035) hazır olunca devralmalı. Önceki yaklaşım (ADR-0026 ek) yalnız yedek HLS
yolunda `Otomatik` (ABR) satırını varsayılan yapıyordu; normal DASH yolunda ve SABR token
bekleyişinde bir şey değiştirmiyordu.

## Karar

**"Önce hızlı aç"** anahtarı (`ParentStore.KEY_PREFER_AUTO_QUALITY`, varsayılan **kapalı**;
oynatıcı ayarları → Oynatma) artık **iki aşamalı** çalışır:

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
