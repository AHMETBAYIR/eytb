# Parite denetimi — İndirme

Kapsam: `download/src/main/kotlin/dev/eytb/download/**`, `app/.../DownloadsScreen.kt`,
`app/.../DownloadRows.kt`, `app/.../DownloadStatus.kt`, `AppContainer` indirme yüzeyi.
Karşılaştırma: `references/newpipe` (NewPipe + GigaDownloader), `references/libretube`
(LibreTube `DownloadService` + `RawByteStreamDownloadProvider`), Flow (yalnız UI iskeleti).

Yöntem: Yalnız okuma. Her bulguda iki taraf dosya:satır ile gösteriliyor. "Daha iyi olurdu"
değil "X şunu yapıyor, biz Y yapıyoruz, sonucu Z" biçimi. ADR'lerden gelen bilinçli
sapmalar bulgu sayılmadı, en sonda listelendi.

| # | Bulgu | Ağırlık |
|---|---|---|
| 1 | Geçici ağ hatasında otomatik yeniden deneme yok | orta |
| 2 | Boş alan / üst sınır kontrolü indirme **bittikten** sonra | orta |
| 3 | Süreç ölürse satır `DOWNLOADING` kalıyor: otomatik devam yok, `.part` hiç süpürülmüyor | orta |
| 4 | `startForeground` her 32 KB'da bir çağrılıyor | orta |
| 5 | İkinci video isteği sessizce düşüyor (kuyruk yok, geri bildirim yok) | orta |
| 6 | Kayıt defteri: fsync'siz tam-dosya yazımı, bozuk satır sessizce kaybolur | orta |
| 7 | Kullanıcı iptali bloklanmış soket okumasını kesmiyor | kucuk |
| 8 | Ağ değişimi / ölçülü bağlantı hiç fark edilmiyor | kucuk |
| 9 | `ENOSPC` tahminle sınıflandırılıyor (errno okunmuyor) | kucuk |
| 10 | Terminal yazımlar durum makinesini atlıyor, `failed()` ölü kod | kucuk |

---

### Geçici ağ hatasında otomatik yeniden deneme yok · ORTA

- biz: `download/.../RangeDownloader.kt:289-291` — `5xx`/`429` yanıtını `Stopped(HTTP_TRANSIENT)`
  olarak **döndürüyor**; `RangeDownloader.kt:323-328` — kısa indirme de aynı şekilde
  döndürülüyor. `DownloadPipeline.kt:188-229` — `Stopped` geldiği anda `keepParts` kararı
  verilip satır `FAILED` yazılıyor; hattın hiçbir yerinde ikinci deneme yok (`download/`
  içinde `retry`/`attempt + 1` geçmiyor, `DownloadPipeline.kt:357` `nextAttempt` yalnız
  **devralıyor**, artırmıyor).
- upstream: `references/newpipe/app/src/main/java/us/shandian/giga/get/DownloadRunnable.java:118-150`
  — `retryCount++ >= mMission.maxRetry` olana kadar **aynı blok** yeniden denenir (blok
  konumu korunur); sınır `DownloadMission.java:163` (`maxRetry = 3`).
  `references/libretube/.../services/DownloadService.kt:305-317` — `numberOfTries < MAX_SEGMENT_RETRIES`
  iken `delay(200)` + tekrar, tükendiğinde `pause(item.id)` (satır `:679` `MAX_SEGMENT_RETRIES = 3`).
  Ayrıca `DownloadMission.java:345-352`: ağ kaynaklı hata kodlarında mission **kuyruktan
  çıkarılmaz** ("can be recovered silently without the user interaction").
- fark: 3 saniyelik bir kopma veya tek bir `503`, 200 MB indirilmiş bir işi kullanıcı
  müdahalesi olmadan "Hata" durumunda bırakıyor; upstream aynı hatayı 3 kez kendi içinde yutuyor.
- öneri: `RangeDownloader.download` içindeki `while (true)` gövdesine `NETWORK`/`HTTP_TRANSIENT`
  için 3 denemeli, artan beklemeli bir sarmalayıcı ekle; kopyalanacak aralık:
  `DownloadRunnable.java:118-150` (blok konumunu koruyan retry) veya
  `DownloadService.kt:305-317` (sayaç + `delay(200)`).

### Boş alan / üst sınır kontrolü indirme **bittikten** sonra yapılıyor · ORTA

- biz: `LocalLibrary.kt:94-101` — `hasRoomFor` KDoc'u "indirme **başlamadan** çağrılır" diyor,
  ama tek çağrı yeri `DownloadPipeline.kt:233-244`: **iki iz de indikten sonra**, mux öncesi.
  İndirme sırasındaki tek kontrol `RangeDownloader.kt:157-164`: `freeBytes() < 32 MB` rezervi
  (`DownloadBudget.MIN_FREE_BYTES`). `maxBytes` (5 GB) ilk bayttan önce hiç sorulmuyor.
- upstream: `references/newpipe/.../download/DownloadDialog.java:845-852` — seçilen akışın
  boyutuyla karşılaştırıp `freeSpace <= size` ise **hiç başlatmıyor**, toast +
  `ACTION_INTERNAL_STORAGE_SETTINGS` açıyor. `DownloadMission.java:316-338` — yazma hatasında
  `errno == ENOSPC` ise `ERROR_INSUFFICIENT_STORAGE` üretip mission'ı kalıcı hata olarak işaretliyor.
- fark: biz 300 MB'ı indirip sonra "yer yok" diyoruz; `NO_SPACE` hatası `.part`'ı siliyor
  (`RangeDownloader.kt:77-78` → `keepsPartial == false`), yani harcanan bant genişliği ve
  indirilen baytlar tamamen çöpe gidiyor.
- öneri: ilk `Content-Range` geldiğinde (`RangeDownloader.kt:265` civarı, `total` ilk kez
  bilindiğinde) çağırana "toplam" haber ver ve pipeline'da o noktada `hasRoomFor` ile
  `maxBytes` kontrolü yap; üst sınır aşılacaksa ikinci izi hiç indirme.

### Süreç ölürse satır `DOWNLOADING` kalıyor: otomatik devam yok, `.part` hiç süpürülmüyor · ORTA

- biz: `DownloadService.kt:43-46` (KDoc) — "uygulama açıldığında `QUEUED`/`DOWNLOADING`
  satırlarından devam edilir" diyor. `LocalLibrary.kt:110-128` — `sweep` yalnız **dosya**
  siliyor; durum geçişi yapan kod yok. `DOWNLOADING → QUEUED` geçişi tanımlı
  (`Staging.kt:157-163`) ama hiçbir yerde çağrılmıyor (`download/` ve `app/` içinde tek
  `withState(QUEUED)` çağrısı `DownloadPipeline.kt:200`, o da yalnız kullanıcı iptali).
  Sonuç zinciri: satır non-terminal kalır → `sweep`'in `isLive`'ı (`LocalLibrary.kt:121-126`)
  o kimlik için **sonsuza dek** `true` döner → 7 günlük `DEFAULT_MAX_AGE_MS` kuralı hiç işlemez.
- upstream: `references/newpipe/.../service/DownloadManager.java:130-236` — servis açılışında
  mission dosyaları tek tek okunur, `isFinished()` değilse yeniden kuyruğa alınır,
  `ERROR_PROGRESS_LOST` ile toparlanır (`loadPendingMissions`).
  `references/libretube/.../services/DownloadService.kt:456-482` — `resumeAll()` tamamlanmamış
  `DownloadItem`'ları DB'den okuyup yeniden başlatır.
- fark: bizde süreç ölümünden sonra indirme yalnız çocuk "Devam et"e basarsa sürüyor ve
  ölü indirmenin `.part`'ı hiç temizlenmiyor; upstream'de servis açılışta kendiliğinden toparlıyor.
- öneri: `AppContainer.downloadLibrary` (`app/.../AppContainer.kt:321-326`) içinde `sweep`'ten
  önce non-terminal satırları `QUEUED`'a çek (ve istenirse tek işi yeniden kuyruğa al);
  kopyalanacak aralık: `DownloadManager.java:130-236`.

### `startForeground` her 32 KB'da bir çağrılıyor · ORTA

- biz: `RangeDownloader.kt:411-443` — `COPY_BUFFER_BYTES = 32 KB`, her okumada `onProgress`
  çağrılıyor → `DownloadPipeline.kt:159-171` `emit()` → `DownloadService.kt:216-223`
  `postProgress` → `DownloadService.kt:282-287` her karede
  `startForegroundCompat(notifications.progress(...))` yani **binder çağrısı** (ana thread'de).
  300 MB'lık bir indirme ≈ 9.600 `startForeground` çağrısı.
- upstream: `references/newpipe/.../service/DownloadManagerService.java:337-343` —
  `updateForegroundState`: `if (state == mForeground) return;` ile `startForeground` **yalnız
  durum değişiminde**; ilerleme ayrı kanaldan gidiyor. `references/libretube/.../services/DownloadService.kt:128-140`
  `notifyForeground()` `onCreate`'te bir kez, ilerleme `updateNotification` (`:371-387`) ile
  yalnız `notificationManager.notify`; tetiklenme sıklığı `RawByteStreamDownloadProvider.kt:100-103`
  `BYTES_PER_REQUEST = 512 KB` (yani 32 KB değil 512 KB'da bir).
- fark: aynı işi biz 16 kat sık ve her seferinde daha pahalı bir API ile yapıyoruz; her
  `startForeground` ana thread'de binder turu.
- öneri: `startForeground`'ı yalnız `state` değişiminde çağır, ara kareleri
  `NotificationManager.notify` + ~500 ms kısıtlamasıyla gönder; kopyalanacak aralık:
  `DownloadManagerService.java:337-343`.

### İkinci video isteği sessizce düşüyor (kuyruk yok, geri bildirim yok) · ORTA

- biz: `DownloadService.kt:157-163` — süren bir iş varsa `Log.i` + `return`; `runOne` hiç
  çağrılmadığı için `DownloadPipeline` **kayıt bile oluşturmuyor**, satır İndirilenler
  listesinde görünmüyor. Üstelik `DownloadService.kt:100-103` yeni istek adına
  `startForegroundCompat(progress(videoId, QUEUED, null))` çağrılmış oluyor: bildirim
  indirmeyen bir videoyu "sırada" diye gösteriyor. Arayüz tarafında
  `app/.../MediaDownloadPrompt.kt:110-114` yalnız `startDownload` + `onDismiss`.
- upstream: `references/libretube/.../services/DownloadService.kt:405-418` — kota dolduysa
  satır **kuyruğa** yazılır (`pause(item.id)`), `:394-397` `mayStartNewDownload()`
  (`DownloadHelper.kt:38` `MAX_CONCURRENT_DOWNLOADS = 6`), `:506-535` `startNextEnqueueDownload()`
  bir iş bitince kuyruğu ilerletir. `references/newpipe/.../DownloadRunnable.java` çok iş
  paralel çalışır, istek hiç düşmez.
- fark: bizdeki "tek iş" kuralı, farklı bir videoya yapılan isteği kuyruğa almıyor, siliyor;
  kullanıcı hiçbir şey göremiyor.
- öneri: isteği en azından `QUEUED` kaydı olarak deftere yaz ve iş bitince sıradakini başlat
  (kopyalanacak aralık: `DownloadService.kt:405-418` + `:506-535`); tek iş sınırı korunur.

### Kayıt defteri: fsync'siz tam-dosya yazımı, bozuk satır sessizce kaybolur · ORTA

- biz: `download/.../DownloadRecord.kt:113-124` — `write()` tüm defteri tek `.tsv` dosyasına
  `writeText` + `renameTo`, **fsync yok** (oysa `Staging.kt:170-178` `syncFile` medya
  dosyaları için var). `DownloadRecord.kt:106-112` — `read()` her satırı `mapNotNull { decode }`
  ile geçiriyor: çözülemeyen satır **sessizce** atılıyor, hiçbir uyarı yok. Tek dosya
  olduğu için kayıp = tüm liste.
- upstream: `references/newpipe/.../service/DownloadManager.java:140-152` — mission **başına
  ayrı dosya** (`Utility.readFromFile(sub)`), okunamayan dosya yalnız kendisi silinip geçiliyor;
  ilerleme her 512 KB'de senkron yazılıyor (`DownloadMission.java:288-293`,
  `writeThisToFileAsync`). `references/libretube/.../db/obj/Download.kt:7-10` — Room tablosu
  (SQLite, atomik + journal).
- fark: bizde defterdeki tek bozuk satır ya da yarım yazma, diskte duran dosyalar için
  "hiç indirme yok" görüntüsü üretiyor; upstream'de bozulma tek indirmeyle sınırlı.
- öneri: `write()` içinde `temp`'i `StagingArea.syncFile(temp)` ile diske indir, sonra rename
  et; `read()`'de `decode` döndürmeyen satırı `.corrupt` dosyasına kopyalayıp logla.

### Kullanıcı iptali bloklanmış soket okumasını kesmiyor · KUCUK

- biz: `DownloadService.kt:74-88` — `ACTION_CANCEL` yalnız `cancelRequested.set(true)` yapıyor.
  Range katmanının iptal yüzeyi yok: `RangeDownloader.kt:405-420` iptal kontrolü her 32 KB
  okumadan **sonra**, `HttpUrlRangeHttp.kt:44-77` bağlantı nesnesi dışarı verilmiyor
  (`RangeHttp` arayüzünde `cancel`/`disconnect` yok).
- upstream: `references/newpipe/.../get/DownloadRunnable.java:171-183` — `interrupt()`
  override'ı `mConn.disconnect()` çağırıyor, yani bloklanmış okuma gerçekten kopuyor.
- fark: 30 s `readTimeout` dolana kadar iptal etkisiz; ekranda satır "Sırada" görünse de
  `.part` büyümeye devam edebiliyor.
- öneri: `RangeHttpResponse`'a `disconnect()` (veya `RangeHttp`'e `cancel(url)`) ekleyip
  `cancelRequested` ile bağla; kopyalanacak aralık: `DownloadRunnable.java:171-183`.

### Ağ değişimi / ölçülü bağlantı hiç fark edilmiyor · KUCUK

- biz: `download/` ve `app/src/main` içinde `ConnectivityManager` / `NetworkCapabilities` /
  `isMetered` geçmiyor (grep: 0 sonuç). İndirme, Wi-Fi'dan hücresel veriye geçişte aynen sürer.
- upstream: `references/libretube/.../services/DownloadService.kt:113-131` —
  `registerDefaultNetworkCallback` + `NetworkHelper.isNetworkMetered` → tüm indirmeler `pause()`.
  `references/newpipe/.../service/DownloadManagerService.java:170-180` — `ConnectivityManager
  .NetworkCallback` + `handleConnectivityState`, tercih `DownloadManagerService.java:323`
  (`downloads_cross_network`), `DownloadManager` tarafında `mPrefMeteredDownloads`.
- fark: bizde ölçülü bağlantıda da indirme sürüyor; ebeveynin sözleşmesinde "indirme" için
  bir ağ kuralı yok, ama sessizce veri harcanması da bilinçli bir karar olarak yazılmamış.
- öneri: `isMetered` iken indirmeyi `QUEUED`'a al ve bildirimde "Wi-Fi bekleniyor" yaz
  (kopyalanacak aralık: `DownloadService.kt:113-131`).

### `ENOSPC` tahminle sınıflandırılıyor (errno okunmuyor) · KUCUK

- biz: `RangeDownloader.kt:436-443` — yazma hatası geldiğinde `freeBytes() < reserveBytes`
  ise `NO_SPACE`, değilse `IO` deniyor: hata nedeni **ölçümle**, çağrının kendisinden değil.
  `DownloadPipeline.kt:216-228` bu ayrımı kayda ve `.part`'ın silinip silinmeyeceğine çeviriyor.
- upstream: `references/newpipe/.../get/DownloadMission.java:316-338` — `ErrnoException`
  cause'undan `ENOSPC`/`EACCES`, `IOException` mesajından `"Permission denied"`/`"ENOSPC"`
  okunuyor ve `ERROR_INSUFFICIENT_STORAGE` / `ERROR_PERMISSION_DENIED` üretiliyor.
- fark: disk tamamen dolu değilken (ör. kota/izin) yazma hatası "IO" olarak raporlanıyor ve
  `.part` siliniyor; ebeveyne "disk dolu" denmesi gereken yerde teknik bir sınıf adı çıkıyor.
- öneri: `copyTo`'nun yakaladığı `IOException`'da cause/mesaj üzerinden `ENOSPC`/`EACCES`
  ayrımını oku; kopyalanacak aralık: `DownloadMission.java:316-338`.

### Terminal yazımlar durum makinesini atlıyor, `failed()` ölü kod · KUCUK

- biz: `DownloadPipeline.kt:204-210`, `:220-227`, `:234-241`, `:291-298`, `:318-326`,
  `:334-338` — hepsi `record.copy(state = ...)` ile doğrudan yazıyor; geçiş doğrulaması
  (`DownloadState.advance`, `Staging.kt:150-163`) yalnız `withState` çağrılan iki yerde
  (`DownloadPipeline.kt:130`, `:247`) işliyor. `DownloadRecord.kt:57-59` `failed()` yardımcısı
  hiç çağrılmıyor (grep: tanım dışında 0 kullanım).
- upstream: `references/newpipe/.../get/DownloadMission.java:316-360` — terminal duruma geçen
  **tek** kapı: `notifyError(int code, Exception err)`, `synchronized`, hata normalleştirmesi
  ve kuyruk bayrağı kararı da orada.
- fark: "geçersiz geçiş çalışma zamanı hatasıdır" sözleşmesi 7 yazımın 5'inde uygulanmıyor;
  bugün tetiklenmiyor ama gelecekteki bir hata bu kontrolsüz yoldan geçer.
- öneri: bütün terminal yazımları `record.failed(reason, now())` / `withState` üzerinden geçir;
  kopyalanacak fikir: `DownloadMission.java:316-360` (tek huni).

---

## Meşru sapmalar (bulgu değil)

- **Paralel parça indirme yok, tek işçi + sıralı iki iz**: `DownloadPipeline.kt:60-72`
  gerekçeli (iki kat bağlantı/iptal yüzeyi, kazanç son iki dakikada ~%30). NewPipe
  `DownloadRunnable` çok thread'li, LibreTube 6 eşzamanlı — bizde tek.
- **Media3 `DownloadManager`/`SimpleCache` kullanılmıyor, el yazımı Range indirici**:
  `RangeDownloader.kt:88-108` gerekçesi (ikinci doğruluk kaynağı + mux zorunluluğu).
  LibreTube da benzer şekilde kendi `HttpURLConnection` yazımını kullanıyor
  (`RawByteStreamDownloadProvider.kt`), yani bu tercih NewPipe'a göre fark, ürüne göre değil.
- **Mux başarısız olursa çift (`PAIRED`) olarak saklanıyor**: `DownloadPipeline.kt:300-326`.
  NewPipe mux'u aynı dosya üzerinde `Mp4FromDashWriter` + `CircularFileWriter` ile yapıyor
  (`Mp4FromDashMuxer.java:15-24`) ve başarısızlıkta dosya bozuk kalıyor; bizim B planı
  kullanıcı için daha iyi, bilinçli sapma.
- **Duraklat/devam, kuyruk döşemesi, çoklu seçim, çalma listesi indirme yok**:
  `DownloadsScreen.kt:63-105` çıkarım listesinde tek tek gerekçelendirilmiş; Flow'un
  `DownloadQueueTile`/`pauseVideoDownload` (`references/flow/.../DownloadsScreen.kt:168`)
  yüzeyleri ürün kapsamı dışı.
- **İlerleme diske yazılmıyor (bellek tahtası)**: `DownloadProgressBoard.kt:8-32`. NewPipe her
  512 KB'de mission metadata'sını diske yazıyor (`DownloadMission.java:288-293`) çünkü
  devam konumu blok ofsetlerinde; bizde konum **dosya boyutu** (`RangeDownloader.kt:111-120`),
  o yüzden ilerleme kaydına ihtiyaç yok. Doğru sapma.
- **Silme onay diyaloğu, geri alma (undo) yok**: Flow undo sunuyor
  (`references/flow/.../DownloadsViewModel.kt:72-80`); bizde onay diyaloğu
  (`DownloadsScreen.kt:220-250`), ADR-0006'nın silme diline uygun.
- **`channelId` zorunlu, indirme = muafiyet değil**: `DownloadRecord.kt:12-27`,
  `LocalPlaybackGate.kt:64-104`. Upstream'de karşılığı yok (allowlist kavramı yok), ADR-0001
  gereği bilinçli.

## Kopyalanabilir kod (özet)

| Ne için | Kaynak aralığı |
|---|---|
| Blok konumunu koruyan sınırlı retry | `references/newpipe/.../get/DownloadRunnable.java:118-150` |
| Sayaç + kısa bekleme + sonra duraklat | `references/libretube/.../services/DownloadService.kt:305-317` |
| `startForeground`'ı yalnız geçişte çağırma | `references/newpipe/.../service/DownloadManagerService.java:337-343` |
| Açılışta mission toparlama | `references/newpipe/.../service/DownloadManager.java:130-236` |
| errno → `ENOSPC`/`EACCES` normalleştirmesi | `references/newpipe/.../get/DownloadMission.java:316-338` |
| `interrupt()` → `mConn.disconnect()` | `references/newpipe/.../get/DownloadRunnable.java:171-183` |
| Ölçülü ağda duraklatma | `references/libretube/.../services/DownloadService.kt:113-131` |
| Kota dolunca kuyruğa alma + sıradakini başlatma | `references/libretube/.../services/DownloadService.kt:405-418, 506-535` |

## Neye bakmadım / doğrulayamadım

- Hiçbir şey derlenmedi, cihazda çalıştırılmadı (denetim salt-okuma).
- `TransformerTrackMuxer`'ın Media3 sürümüne özgü davranışı (watchdog, `release()` ihtiyacı,
  `setDurationUs(0)` sınırı) Media3 kaynağı okunmadan doğrulanmadı; bu yüzden bulgu yazılmadı.
- `data-extractor`'ın ürettiği `durationSeconds`'ın 0/negatif olabildiği durum (canlı yayın)
  ve bunun `DownloadPipeline.kt:260`'taki `durationUs` çarpımına etkisi doğrulanmadı.
- `LocalLibrary.delete` (`LocalLibrary.kt:71-77`): `.tmp` taraması `TrackKind.entries`
  döngüsünün **içinde**, yani iki kez çalışıyor; davranış bozulmuyor (idempotent), bu yüzden
  bulgu sayılmadı ama döngü dışına alınmalı.
- `HttpUrlRangeHttp`'nin 302 sonrası `Range` başlığını koruduğu iddiası (`HttpUrlRangeHttp.kt:27-31`)
  test edilmedi; yalnız kod okundu.
