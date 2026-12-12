# Ticket 09 + 10 — İndirme hattı: mux, servis, depolama, iptal

**Tarih:** 2026-12-12 · **Kapsam:** `.scratch/eytb-v1/issues/09-indirme.md`, `10-indirme-iptali-butce.md`
**Yöntem:** Media3 1.11.1 kaynak jar'ları okundu (`media3-transformer`, `-muxer`, `-extractor`, `-exoplayer`, `-datasource`; satır numaraları bu sürümün `-sources.jar`'ındandır). NewPipe/LibreTube/Flow/WizeStream kodu `references/` altında okundu. Android FGS/depolama/backup davranışı birincil dokümanlardan doğrulandı (linkler §Kaynaklar). Ek olarak **çalıştırılan** bir ölçüm var: extractor spike'ının classpath'i ile gerçek YouTube DASH akışlarının mime/codec/byte boyutu ve MP4 box yapısı çıkarıldı (`$TMPDIR/eytb-spike`, repo dışı). Gradle çalıştırılmadı, kod/değişken dosya değiştirilmedi.

> **Sürüm durumu (bugün):** Media3 stable **1.11.1**, `1.12.0-rc01` yayında (Google Maven metadata, `lastUpdated 2026-11-25`). Tüm media3 modülleri **aynı sürümde** olmak zorunda. `app/build.gradle.kts` bugün hiç media3 içermiyor; bu ticket ilk media3 bağımlılığını getiriyor.

---

## TL;DR — önerilen hat

```
                     ┌─ içerik kapısı (tek karar noktası) ─┐
[1] resolve(video) ──┤  PolicyEngine.decide(video, channel) │──► PlayableMedia
                     └──────────────────────────────────────┘      │
                                                                   ├─ Remote(videoUrl, audioUrl)
                                                                   └─ Local(path, duration)
                                                                        ▲
[2] indir (kendi yazdığımız Range/HTTP indirici)  ──► filesDir/downloads/.tmp/<id>.v.part
                                                  ──► filesDir/downloads/.tmp/<id>.a.part
[3] mux: Media3 Transformer, Composition(2 sequence) + setTransmuxAudio/Video(true)
                                                  ──► filesDir/downloads/.tmp/<id>.mp4.part
                                                  ──► fsync + atomic rename ──► <id>.mp4
[4] tek foreground servis: indirme = dataSync, mux = dataSync (v1) / mediaProcessing (API 35+)
[5] oynatma: MediaItem("eytb://video/<id>") → özel MediaSourceFactory → kapı → Local: FileDataSource / Remote: iki akış + MergingMediaSource
```

Kararların tek satırlık özeti:

| Soru | Karar |
|---|---|
| Mux | **(a) Media3 Transformer**, `setTransmuxAudio(true)` + `setTransmuxVideo(true)` ile remux. (c) iki dosya + `MergingMediaSource` geçerli bir B planı; (b) 1.9k satır GPL Java; (d) ffmpeg elenmiş. |
| İndirici | **Media3 `DownloadManager` kullanma** — mux'tan önceki aşama olduğu için cache bir "staging" alanına indirgeniyor; **kendi Range indiricimiz** (≈250–400 satır, JVM'de test edilebilir). |
| Depolama | **`filesDir/downloads/`** (dahili). `getExternalFilesDir` yalnızca taşma valfi. `MediaStore`/SAF elendi. |
| FGS | Tek servis, `dataSync`; mux aynı serviste. `mediaProcessing` semantik olarak daha doğru ve ayrı 6 saat bütçesi verir; API 35+ için B planı. |
| İptal | Oynatma anında **dosyanın `channel_id`'si** üzerinden kapı; dosya **silinmez**, `REVOKED` işaretlenir; asıl güvence kapı, silme değil. |
| Çevrimdışı yol | `MediaItem` içine **mutlak yol koymak yasak**; sentetik şema + kapıyı çağıran `MediaSourceFactory`. |

---

## 1. Ayrı ses + videoyu tek oynatılabilir dosyaya getirmek

### 1.0 Ölçülen girdi (tahmin değil)

Extractor `v0.27.1` ile üç video çözüldü, `HTTP HEAD` ile `Content-Length` alındı, ilk 32–64 KB indirilip MP4 box'ları yüründü:

```
Big Buck Bunny (aqz-KE-bpKQ, 635 s)   muxed=0  720p avc1 itag 398: 877 kbit/s
Rick Astley     (dQw4w9WgXcQ, 213 s)  muxed=0  720p avc1 itag 136: 993 kbit/s
Sintel          (eRsGyueVLvQ, 888 s)  muxed=0  720p avc1 itag 136: 531 kbit/s
audio (hepsinde) itag 140 audio/mp4 aac: 129 kbit/s
```

720p mp4 akışının ilk 64 KB'ı:

```
ftyp size=28  brand='dash'  compat=[iso6, avc1, mp41]
moov size=714   mvhd, mvex, trak
sidx size=2084
moof size=1244  mfhd, traf
mdat size=30806
HTTP 206 (Range destekli)
```

Ses akışı aynı yapıda (`ftyp` brand `dash`, `moov`+`mvex`, `sidx`, `moof`/`mdat`, 206). Yani elimizdeki girdi **indexed fragmented MP4**, WebM değil. Bu, aşağıdaki iki gerçeği sabitliyor:

- Media3 `FragmentedMp4Extractor` bu dosyayı tanır: `.mp4` için `DefaultExtractorsFactory` önce `FragmentedMp4Extractor`'ı dener, `Sniffer.sniffFragmented` `mvex`/`moof` gördüğünde kabul eder; major brand `dash` listede olmasa da uyumlu brand'ler (`iso6`, `avc1`, `mp41`) kabul ettirir. `sidx`, `ChunkIndex` seek map'ine çevrilir → input seekable olur (süreyi yine de `setDurationUs` ile önden ver, §1.1).
- NewPipe'ın `Mp4DashReader`'ı da tam olarak bunu bekler (`BRAND_DASH = 'dash'`, `moof`/`mdat` çiftleri) — yani (b) seçeneği de bu girdiyle çalışır.

**Seçim kuralı (kritik):** indirilecek çift **aynı konteynerde** olmalı: `video/mp4` (avc1) + `audio/mp4` (aac). `getVideoOnlyStreams()` aynı çözünürlük için VP9/AV1 `webm` de döndürüyor; "en yüksek kalite" diye itag 248 (vp9) seçilirse mux MP4 içine VP9 yazar (destekli ama VLC/eski cihaz uyumu düşer) veya ses Opus'a kayarsa uyum iyice bozulur. Kalite seçimi **(yükseklik, mime, codec) üçlüsüne** göre yapılmalı, sadece bitrate'e göre değil.

### 1.1 (a) Media3 `Transformer` — gerçek API durumu

Bugünkü hâli (1.11.1), tamamı `@UnstableApi`:

```kotlin
val video = EditedMediaItem.Builder(MediaItem.fromUri(videoFile))
    .setDurationUs(durationSeconds * 1_000_000)   // süre önden verilir (aşağıya bak)
    .build()
val audio = EditedMediaItem.Builder(MediaItem.fromUri(audioFile)).build()

val composition = Composition.Builder(
        EditedMediaItemSequence.withVideoFrom(listOf(video)),
        EditedMediaItemSequence.withAudioFrom(listOf(audio)),
    )
    .setTransmuxAudio(true)      // ← bunlar olmadan yeniden kodlar
    .setTransmuxVideo(true)
    .build()

Transformer.Builder(context)
    .setLooper(muxThread.looper)       // Builder.setLooper var; servis main thread'e bağlı değil
    .setMuxerFactory(DefaultMuxer.Factory().setVideoDurationUs(videoDurationUs))
    .addListener(listener)             // onCompleted(composition, ExportResult) / onError(...)
    .build()
    .start(composition, outputPath)    // dosya yolu; SAF Uri değil
```

Doğrulanan maddeler:

- **`setTransmuxAudio/Video` opsiyonel değil.** `TransformerUtil.shouldTranscodeAudio()` ve `shouldTranscodeVideo()` şöyle başlar: *"if composition.sequences.size() > 1 … return !composition.transmuxAudio"*. İki sequence'li (ses + görüntü) bir composition'da varsayılan `false`, yani **her iki track de yeniden kodlanır**. Mux maliyeti bu yüzden kat kat artar (sayılar aşağıda). `Composition.Builder.setTransmuxAudio/Video` (1.11.1'de mevcut) mutlaka set edilmeli.
- **Transmux yolunda codec açılmaz.** Karar `false` dönünce `EncodedSampleExporter` (181 satır) encoded buffer'ları doğrudan muxer'a yazar; decoder/encoder yok. Yani iş **I/O + sample tablosu**.
- **Çıktı biçimi:** varsayılan `DefaultMuxer.Factory` → `InAppMp4Muxer` → `Mp4Muxer`. Desteklenen video codec'leri AV1/H.263/H.264/H.265/MP4V/VP9/APV/Dolby Vision; ses AAC/AMR/Opus/Vorbis/RAW/IAMF. Bizim çiftimiz (avc1 + aac) tam kapsamda. `attemptStreamableOutput` varsayılan `true` → moov başa yazılmaya çalışılır (tamamlanmış dosya ileri-geri sarılabilir).
- **Süre:** fMP4'ün `sidx`'i var, ExoPlayer süreyi çıkarabilir; yine de `EditedMediaItem.setDurationUs()` ile önden vermek hem muxer'ın `mvhd`'sini garanti eder hem de ileride oynatıcı süresi için tek doğruluk kaynağı olur (extractor'dan gelen `durationSeconds`). Ses/video süreleri birkaç yüz ms farklıysa `DefaultMuxer.Factory.setVideoDurationUs(...)` ile video track süresi sabitlenir.
- **Thread:** `Transformer` tek bir Looper'a bağlı; `start()` o thread'den çağrılmalı, listener de oraya post edilir. Servis içinde `HandlerThread` looper'ı vermek en temizi (`Builder.setLooper`).
- **Progress/cancel:** `getProgress(ProgressHolder)` + `PROGRESS_STATE_AVAILABLE`; `cancel()` çıktı dosyasını **silmez** (temizliği biz yaparız).
- **minSdk:** transformer AAR manifesti `minSdkVersion 23` → 26 hedefiyle uyumlu.
- **DASH-fragmented girdi:** evet. `FragmentedMp4Extractor` sniff + `sidx`→`ChunkIndex`. (Yukarıdaki box ölçümü.)
- **Foreground service gerekir mi?** API zorunlu kılmıyor; `Transformer` kendi servisini kurmaz, çağıranın process'inde çalışır. Ama process arka planda öldürülürse export yarıda kalır ve çıktı **finalize edilmemiş** olur. Bu yüzden indirme servisi zaten açıkken mux'u aynı serviste çalıştırmak doğru (§3).

**Hız tahmini (işaretli: unverified — bu cihazda ölçülmedi).** 20 dk 720p ≈ 230 MB video + 19 MB ses. Transmux = ~250 MB oku + ~250 MB yaz + sample tablosu (≈36k video + ≈56k ses sample'ı). Orta seviye bir tablette eMMC/UFS üzerinden efektif 20–60 MB/s ile **5–25 s**. Aynı iş, transmux bayrakları unutulursa: 36.000 kare 720p30'u decode+encode etmek; orta seviye SoC'de donanım encoder ~100–200 fps → **3–6 dk**, üstüne decode ve termal → **4–10 dk** ve belirgin batarya. Yani `setTransmux*` **15 saniye ile 5 dakika arasındaki fark**. Doğrulama protokolü: `start()` anı ile `onCompleted` arasındaki süreyi logla, `ExportResult.fileSize`'ı raporla, aynı videoyu (a) bayraklarla (b) bayraksız dene; `dumpsys batterystats` ile enerji farkını al. **Ölçüm yapılmadan "hızlı" denmemeli.**

**LibreTube kanıtı ve uyarısı.** `references/libretube/app/src/main/java/com/github/libretube/util/MediaExporter.kt:31-38` tam bu şekilde iki dosyayı Transformer ile mux'luyor ve üretimde (export diyalogu) çalışıyor — yani Transformer'ın YouTube DASH fMP4 çiftini mux'layabildiğine dair saha kanıtı var. Ama `setTransmux*` çağrılmıyor (`:34-36`); 1.11.1 kuralına göre bu **yeniden kodlama** demek. Kopyalanacak kod değil, kaçınılacak örnek. (LibreTube media3 1.9.2 pinliyor; kural 1.9.2'de ayrıca doğrulanmadı.)

### 1.2 (b) NewPipe `Mp4FromDashWriter`

`references/newpipe/app/src/main/java/org/schabi/newpipe/streams/Mp4FromDashWriter.java` 912 satır, `Mp4DashReader.java` 943 satır, `streams/io/SharpStream.java` 70 satır; `Mp4FromDashMuxer` (`us/shandian/giga/postprocessing/Mp4FromDashMuxer.java:18-25`) postprocessing adımında `parseSources → selectTracks(0,0) → build(out)` çağırıyor. Girdi beklentisi bizim dosyalarımızla birebir uyumlu (`BRAND_DASH`, `moof`/`mdat`; `Mp4DashReader.java:45,193-244`). NewPipe bunu `DownloadDialog.java:1069`'da seçiyor.

Değerlendirme: **çalışır ama sahiplenilmemeli.** ~1.9k satır GPLv3 kodu, kendi sample-table/box yazıcısı, WebM desteği yok (VP9/Opus seçilirse ayrı bir `OggFromWebMWriter` gerekir), ADR-0002'nin "ince uygulama" ruhuna aykırı. **B planı** olarak değerli: Transformer bir itag çiftinde takılırsa, aynı girdiyle çalıştığı kanıtlanmış tek alternatif bu.

### 1.3 (c) İki dosyayı ayrı saklayıp `MergingMediaSource` ile oynatmak

LibreTube'un **çevrimdışı oynatma** için yaptığı tam olarak bu: `references/libretube/app/src/main/java/com/github/libretube/services/OfflinePlayerService.kt:145-193` — video ve ses için ayrı `ProgressiveMediaSource.Factory(FileDataSource.Factory())`, sonra `MergingMediaSource`. Mux yalnızca "dışa aktar"da yapılıyor (`ui/dialogs/DownloadExportDialog.kt:37-66`).

Artıları: **sıfır CPU, sıfır ek yer, sıfır ikinci aşama, sıfır mux hatası**; A/V senkronu oynatıcının işi; indirme yarıda kalırsa iki dosya da anlamlı.
Eksileri:
1. Ticket 09'un kabul kriteri "ses ve video … **birleştirme yapılır**" ifadesini karşılamaz (spec sapması; ADR gerekir).
2. `Media3 MediaSession` `MediaItem` tabanlıdır. `DefaultMediaSourceFactory.createMediaSource()` içinde özel şema kancası **yok** (kaynak: `source/DefaultMediaSourceFactory.java`, `createMediaSource` gövdesi yalnızca SSAI/`externally-loaded-image` özel durumlarını tanır). Yani (c), kendi `MediaSourceFactory`'mizi yazmayı zorunlu kılar (≈40 satır). Bu zaten kapı için yapılacak iş (§6) — yani ek maliyet küçük.
3. İki dosya da tek başına oynatılabilir (sessiz MP4 + M4A). Muxlanmış tek dosya da öyle. Güvenlik açısından fark yok.

### 1.4 (d) ffmpeg

**Elenmiş, üç bağımsız nedenle:**
1. `targetSdk 29+` için W^X: uygulama home dizininden `execve` yasak ("Removed execute permission for app home directory", Android 10 davranış değişikliği). Binary yalnızca APK içinde `lib*.so` olarak `nativeLibraryDir`'den çalıştırılabilir → `jniLibs` + `useLegacyPackaging` hilesi, ABI başına paket.
2. FFmpegKit (standart Android sarmalayıcı) **arşivlenmiş** (GitHub API: `archived: true`); bakımı yok.
3. arm64 tek ABI'de bile +10–30 MB, NDK derleme zinciri, GPL/LGPL uyum muhasebesi. Media3'ün kendi muxer'ı ihtiyacı karşılıyor.

### 1.5 Karar

**(a) Transformer + transmux bayrakları.** Gerekçe: girdi yapısı doğrulandı, codec kapsamı tam, çıktı tek standart MP4, API olgun (LibreTube üretimde kullanıyor), maliyet I/O sınırlı ve FGS ile güvenli. (c) ikinci sırada: eğer cihaz testinde Transformer bir itag çiftinde A/V kayması veya süre sorunu çıkarırsa, mux'u bırakıp (c)'ye geçmek **mimariyi bozmaz** — çünkü kapı ve `MediaSourceFactory` zaten var; yalnızca `Local` çözümlemesi iki yola döner.

---

## 2. Media3 `DownloadManager` mı, kendi indiricimiz mi?

### 2.1 Media3 `DownloadManager` neyi bedava veriyor (kaynakla)

| Yetenek | Kanıt |
|---|---|
| Kalıcı kuyruk/durum: `DownloadIndex` SQLite tablosu (`id, uri, custom_cache_key, data BLOB, state, content_length, stop_reason, failure_reason, percent_downloaded, bytes_downloaded, …`) | `offline/DefaultDownloadIndex.java` `TABLE_SCHEMA` (~285-310) |
| Durum makinesi: `STATE_QUEUED/STOPPED/DOWNLOADING/COMPLETED/FAILED/REMOVING/RESTARTING` | `offline/Download.java:71-89` |
| Duraklatma nedeni kalıcı (`stopReason`) | `DownloadManager.java:454-466` |
| Eşzamanlılık: 3 paralel indirme | `DownloadManager.java:152` |
| Retry: en az 5 deneme, gecikme `min((n-1)*1000, 5000)` ms | `DownloadManager.java:155`, `:1390-1392` |
| Şart izleme (ağ/şarj/idle) + `Scheduler` | `DownloadManager.java:332-359`; `DownloadService.java:600-603` (API 31+ arka plandan FGS başlatma yasağı yüzünden scheduler kapatılır) |
| Foreground bildirimi + kanal | `DownloadNotificationHelper.buildProgressNotification` `:64`; `DownloadService.java:927-940` (`DATA_SYNC`, `"dataSync"`) |
| Android 15 timeout davranışı hazır | `DownloadService.onTimeout(int,int)` → `stopSelf()` `:704-707` |
| Görev kartından kaydırınca devam | `DownloadService.onTaskRemoved` sadece bayrak set eder `:699-702` |
| Cache üzerinden çevrimdışı okuma | `CacheDataSource.Factory().setCache(...)` (doküman: "Playing downloaded content") |
| `contentId` dışında keyfi metadata | `DownloadRequest.Builder.setData(byte[])` |
| Özel indirici (URL yenileme vb.) | `DownloaderFactory` + `DownloadManager(Context, WritableDownloadIndex, DownloaderFactory)` `:237` |

### 2.2 Nerede oturmuyor

1. **Birim "URL", bizim birimimiz "video (çift)".** İki track iki ayrı `DownloadRequest`; ikisi arasında atomiklik yok. Biri `COMPLETED`, diğeri `FAILED` olursa yarım çift elimizde kalır; "hepsi ya da hiçbiri" kuralını biz yazarız.
2. **Depolama biçimi dosya değil, span.** `SimpleCache` içerikleri `<id>.<offset>.<length>.v3.exo` adlı parçalara böler (`datasource/cache/SimpleCacheSpan.java:33-39`), içerik indeksi ayrı bir DB'dedir. Media3 dokümanı açıkça "download dizininden doğrudan dosya okumayın" der. Mux için girdiyi **CacheDataSource üzerinden** okutmak gerekir (`MediaItem` + aynı `customCacheKey` + `DefaultMediaSourceFactory.setDataSourceFactory(cacheFactory)`) — çalışır ama dolambaçlı. (`customCacheKey` yalnızca progressive indirmede serbest; DASH/HLS/SS'te `null` olmak zorunda, `DownloadRequest.java:203-205`. URL yenilendiğinde resume'ın çalışması için progressive yolda bu anahtar şart.)
3. **Tepe disk 2× (mux'un doğal maliyeti) + cache temizliği bizde.** Mux bitene kadar ham çift (≈final boyut) + çıktı aynı anda durur; bu her iki tasarımda da böyle. Fark: `DownloadManager`'da ham çift span dosyalarıdır ve `NoOpCacheEvictor` zorunlu olduğu için tahliye/temizlik tamamen bize kalır; bizim tasarımda `.part` dosyalarıdır ve `rename` sonrası tek `delete` yeter.
4. **İki ayrı depolama ve iki ayrı yaşam döngüsü.** Cache dizini + `DefaultDownloadIndex` DB'si (DB, `StandaloneDatabaseProvider` ile uygulamanın databases dizininde). "Ayarlar → Önbelleği temizle" yalnızca `cacheDir`'i siler; indeks kalır → tamamlanmış görünen ama içeriği olmayan kayıtlar. (ExoPlayer demo'su indirmeleri `getExternalFilesDir(null)/downloads`'a koyar — `DemoUtil.java:190` — yani cache dizini seçimi uygulamaya kalır; yanlış seçim bu tuzağı doğurur.)
5. **Mux aşaması `DownloadService`'e sığmaz.** `ForegroundNotificationUpdater.update()` her bildirim yenilemesinde `startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC, "dataSync")` çağırır (`:927-940`). Yani servis, mux için `mediaProcessing` tipine geçemez; ikinci bir servis gerekir.
6. **URL ömrü.** googlevideo URL'leri `expire`/`lsig` taşır (spike: parametre listesinde `expire`). Media3'ün 5 denemesi ~15 saniyede tükenir; 6 saat sonra devam eden bir indirme 403 alır ve `STATE_FAILED`'a düşer. Çözüm özel `DownloaderFactory` (unstable API) → "403'te yeniden çöz, Range ile devam et".
7. **`@UnstableApi`.** `androidx.media3.exoplayer.offline` paketinin tamamı unstable; her media3 yükseltmesinde API kayması riski.

### 2.3 Karar: transferi kendimiz yazalım

Gerekçe: mux zorunlu olduğu anda `DownloadManager`'ın değeri "geçici bir staging alanı"na düşüyor; buna karşılık ikinci bir doğruluk kaynağı (DownloadIndex), ikinci bir depolama biçimi (span'ler), `CacheDataSource` üzerinden mux dolambaçı ve `DownloadService` tip çatışması getiriyor. Bizim ihtiyacımız olan şey küçük:

```
sınıf RangeDownloader(http: HttpSource, clock, freeSpace)   // enjekte edilebilir HTTP seam'i → JVM testi
  download(url, dest: File, expectedBytes: Long?, onProgress): Result
    - File.length()'ten başlar, "Range: bytes=N-" (spike: 206 doğrulandı)
    - 403/410 → onRefresh() ile yeni URL (extractor yeniden çözülür), kaldığı yerden devam
    - 8 KB–512 KB tampon (LibreTube: 512 KB parça, `RawByteStreamDownloadProvider.kt:107`)
    - her chunk'ta iptal + disk kontrolü
```

Referans: LibreTube'un `RawByteStreamDownloadProvider.kt`'si **108 satır** ve `DownloadProvider.kt:25-33` arayüzüyle ayrılmış; yani bu iş gerçekten bu boyutta. Buna karşılık `DownloadManager`'ı doğru kullanmak için yazacağımız şey: özel `DownloaderFactory`, çift atomikliği, `mediaProcessing` için ikinci servis, cache→dosya mux köprüsü, DownloadIndex↔Room senkronizasyonu. Kazanç net değil.

**Koşullu istisna:** Eğer §1.3'e (mux yok, iki dosya + `MergingMediaSource`) geçilirse **`DownloadManager` yeniden iyi bir tercih olur**: tasarım şekli tam olarak "birden çok track'i cache'e indir, `CacheDataSource` ile oynat"tır ve `SimpleCache` + `NoOpCacheEvictor` + `CacheDataSource` üçlüsü bu iş için var. O senaryoda kararı yeniden açalım.

---

## 3. Foreground service

### 3.1 Ne ilan edilir

```xml
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC"/>
<!-- yalnızca §3.4'teki mediaProcessing varyantını seçersek: -->
<!-- <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING"/> -->
<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>

<service android:name=".download.DownloadService"
         android:exported="false"
         android:foregroundServiceType="dataSync"/>
```

- **Android 14 (API 34) sertleşmesi:** manifestte tip yoksa `startForeground()` → `MissingForegroundServiceTypeException`; tipin izni yoksa `SecurityException`. En iyi uygulama `ServiceCompat.startForeground(id, notif, tip)`; API 26–28'de tip parametresi yok sayılır (androidx-core). (Android 14 "Foreground service types are required".)
- **Android 13+** `POST_NOTIFICATIONS` runtime izni: verilmezse FGS yine çalışır ama bildirim görünmez — çocuk ilerlemeyi göremez. İzin, **ebeveyn modundaki ilk kurulumda** istenmeli.
- **Android 15 (API 35) `BOOT_COMPLETED` yasağı:** `dataSync` (ve `mediaProcessing`, `mediaPlayback`) FGS'i boot alıcısından başlatılamaz. Dolayısıyla indirmeleri **boot'ta otomatik devam ettirmeyin**; uygulama açıldığında devam edin. (`RECEIVE_BOOT_COMPLETED` eklemeyin.)

### 3.2 Süre limitleri (targetSdk 36 için doğrulanmış sayılar)

- `dataSync` ve `mediaProcessing`: **24 saatlik pencerede toplam 6 saat**, **tip başına ayrı** sayaç. `mediaProcessing` Android 15'te eklendi.
- Süre dolunca sistem `Service.onTimeout(int startId, int fgsType)` çağırır; servis **birkaç saniye içinde `stopSelf()`** çağırmalı, yoksa `RemoteServiceException: "A foreground service of type … did not stop within its timeout"`.
- Sayaç, **kullanıcı uygulamayı öne getirdiğinde sıfırlanır**.
- Tip bütçesi tükendiyse yeni bir FGS başlatmak `ForegroundServiceStartNotAllowedException` ("Time limit already exhausted for foreground service type …") verir; kullanıcı uygulamayı öne getirene kadar.
- `Service.onTimeout` yalnızca API 35+; Android 14 ve altında tip süresi dolduğunda sistem uygulamayı **cache'ler** (doküman: "system immediately caches the app").

**eytb için pratik sonuç:** 20 dakikalık bir video indirmesi 6 saatin yanına yaklaşmaz. Limit yalnızca "bütün sezonu indir" gibi patolojik kuyruklarda devreye girer. Yine de `onTimeout` override edilmeli (logla, durumu `QUEUED`'a yaz, `stopSelf`), çünkü sessizce öldürülmek ilerlemenin kaybolması demek.

### 3.3 İlerleme ve arka plana atılma

- Bildirim: düşük önemde kanal, `setOngoing(true)`, `setOnlyAlertOnce(true)`, `setProgress(100, yüzde, false)`; iptal aksiyonu **`PendingIntent.getService`** ile (ayrı `BroadcastReceiver` gerekmez; dışa açılan yüzey olmasın).
- Mux aşaması için aynı bildirimde determinate ilerleme: `Transformer.getProgress()` (input `sidx` sayesinde süre bilindiği için yüzde hesaplanabilir); bilinmiyorsa indeterminate.
- Uygulama arka plana atılınca: FGS çalışmaya devam eder (asıl amaç bu). Görev kartından kaydırma **durdurmaz** (davranışı biz belirleriz; media3'ün `DownloadService`'i bilinçli olarak devam eder). Zorla durdurma (force stop) servisi öldürür → durum kalıcı olmalı, açılışta `.part` dosyalarından devam edilmeli.
- Wakelock: gerekmiyor; Media3 `DownloadService` de almaz. Mux, indirme servisi açıkken çalıştığı için process canlı kalır. `Transformer`'ın **10 saniyelik muxer watchdog**'u var (`DEFAULT_MAX_DELAY_BETWEEN_MUXER_SAMPLES_MS = 10_000`; `ERROR_CODE_MUXING_TIMEOUT` ile export'u iptal eder) — kapatmayın, oluşursa "yeniden dene" olarak ele alın.

### 3.4 Mux `dataSync` mi `mediaProcessing` mi?

İkisi de savunulabilir:
- `mediaProcessing` dokümanının **tam örneği** bu: "download an audio file and need to convert it to a different format before playing it". Ayrı 6 saat bütçesi var. Ama API 35+ ve servis içinde tip değiştirmek (dataSync → mediaProcessing) ara sırada `startForeground` çağrısı gerektirir; media3'ün `DownloadService`'i bunu yapamaz (bizim servisimiz yapabilir) ve **çalışırken tip değiştirme davranışı cihazda doğrulanmalı (unverified)**.
- `dataSync` dokümanı da açıkça **"Local file processing"** ve **"Import or export operations"** diyor; yani mux'u da kapsıyor. Tek tip, tek bütçe, tip değiştirme riski yok.

**v1 kararı:** tek servis, tek tip: **`dataSync`**. İndirme ve mux aynı canlı serviste, arada boşluk yok (arka planda ikinci bir FGS başlatma yasağına yakalanmamak için). `mediaProcessing`'e geçiş, "mux süresi 6 saati aşan kuyruklar" gerçekten görülürse yapılacak bir iyileştirme; o zaman `startForeground(id, notif, MEDIA_PROCESSING)` yalnızca `SDK_INT >= 35` iken çağrılır.

---

## 4. Depolama

### 4.1 Seçenekler

| | izin | API 26–29'da başka uygulama görebilir mi? | API 30+ | "Önbelleği temizle" | Kaldırma | Auto Backup | Kapasite |
|---|---|---|---|---|---|---|---|
| **`filesDir` (dahili)** | yok | **hayır** (sistem engeller) | hayır | silinmez | silinir | varsayılan **dahil** (dışla!) | /data ile ortak |
| **`getExternalFilesDir`** | yok | **evet** — Android 11 öncesi çapraz-uygulama koruması yok; Android 10'da legacy storage'lı, 9 ve altında her dosya yöneticisi okuyabilir | hayır (Android 11 değişikliği; SAF `Android/data`'yı seçemez; `MANAGE_EXTERNAL_STORAGE` bile erişemez) | silinmez | silinir | varsayılan **dahil** (dışla!) | genelde aynı volume; SD varsa farklı |
| **MediaStore** | 29+ yok / 26–28'de `WRITE_EXTERNAL_STORAGE` | evet (galeri) | evet (galeri) | silinmez | **silinmez** (yetim) | MediaStore dışı | paylaşılan |
| **SAF (ağaç)** | yok (picker) | evet | evet | silinmez | **silinmez** | dışı | kullanıcı seçer |

Kanıtlar: app-specific depolama dokümanı ("other apps cannot access internal storage"; "external … possible for another app to access these directories if that app has the proper permissions"; "files saved in app-specific storage are removed" on uninstall; internal "tend to be small"); Android 11 depolama değişikliği ("apps can no longer access files in any other app's dedicated, app-specific directory"; SAF `Android/data` seçemez); `MANAGE_EXTERNAL_STORAGE` dokümanı ("apps … still can't access the app-specific directories that belong to other apps"); Auto Backup dokümanı (varsayılan olarak `getFilesDir()` ve `getExternalFilesDir()` **dahil**, `getCacheDir()` hariç, kota **25 MB**).

### 4.2 Boyut (ölçüme dayalı)

Ölçülen 720p AVC: 0.53–1.0 Mbit/s (animasyon/film); hareketli müzik videosu 0.99 Mbit/s. Gerçek dünya 720p vlog'ları çoğunlukla 1.5–2.5 Mbit/s. Ses itag 140: 129 kbit/s.

| Kalite | 20 dk video | + ses | **toplam (planlama)** |
|---|---|---|---|
| 480p (itag 135) | 47–80 MB | 19 MB | ~70–100 MB |
| 720p (itag 136/398) | 80 MB (ölçülen düşük, animasyon) – 375 MB (tipik yüksek, 2.5 Mbit/s) | 19 MB | **~100–395 MB → planlama 300 MB** |
| 1080p (itag 137) | 225–450 MB | 19 MB | ~250–470 MB |

Mux sırasında tepe tüketim **2×**: `.v.part` + `.a.part` + `.mp4.part` aynı anda. Yani tek bir 720p indirmesi için ~600 MB boş alan gerekir.

**Çocuk tableti bütçesi:** 32 GB cihaz, ~10 GB boş varsayımıyla: uygulama üst sınırı **5 GB** (≈16 video @300 MB) + **1 GB güvenlik payı**; ebeveyn modunda 1–10 GB arası ayarlanabilir. 480p seçeneği sunulursa aynı bütçe ~2.5× daha fazla video demek.

**Dolduğunda ne yapılır:** indirme başlamadan önce tahmin = `duration × (videoBitrate + audioBitrate)/8 × 1.1`, ve ilk istekte `Content-Length` ile teyit; yeterli alan yoksa **başlatma**, "yer yok" + silinebilir liste göster. İndirme sırasında `ENOSPC` → `FAILED`, `.part` silinir. Otomatik tahliye yalnızca ebeveyn açıkça açtıysa (WizeStream'in `OfflineLibrary`'sindeki `RetentionRules` benzeri: `latest`/`budget`/`deleteWatched`); aksi hâlde çocuğun izlediği içerik habersiz silinmez.

### 4.3 Karar

**`filesDir/downloads/`.** Gerekçe: minSdk 26 → API 26–29 cihazlarda app-specific harici dizin, depolama izni olan bir dosya yöneticisi tarafından okunabilir; ürünün "çocuğun dosya tarayıcısına görünmez" hedefini yalnızca dahili depolama garanti eder. Kapasite kaybı yok: SD kartı olmayan cihazlarda `/data` ile emüle harici depolama aynı volume. Yalnızca `getExternalFilesDir(null)` **taşma valfi** olarak kullanılır (dahili dolduğunda, ebeveyne görünür bir uyarıyla) ve asla paylaşılan depolama.

> **Spec sapması:** ticket 09 "uygulamaya özel **harici** dizin" diyor. Yukarıdaki kanıtla bu satırın "uygulamaya özel dizin (varsayılan dahili; taşmada harici)" olarak düzeltilmesi gerekir.

**Dosya düzeni:**

```
files/downloads/<videoId>.mp4              # muxlanmış, tek, oynatılabilir
files/downloads/.tmp/<videoId>.<attempt>.v.part
files/downloads/.tmp/<videoId>.<attempt>.a.part
files/downloads/.tmp/<videoId>.<attempt>.mp4.part
```

- Aynı dosya sisteminde `.part` → final **atomic rename**; okuyucu asla yarım dosya görmez.
- Açılışta GC: `.tmp/` içinde DB'de karşılığı olmayan veya `created_at` > 7 gün olan dosyaları sil.
- Dosya adı `videoId` (opak değil ama zaten herkese açık bir kimlik); **başlık dosya adına yazılmaz** (ebeveyn/çocuk dosya adından içerik çıkaramaz, tema sızmaz).
- `allowBackup="false"` **zorunlu**: Auto Backup varsayılan olarak `getFilesDir()` **ve** `getExternalFilesDir()`'i içerir, kota **25 MB**'dır. Yüzlerce MB'lık indirmeler bu kotayı anlamsız kılar, yedek akışını bozar ve kotaya sığan hassas veriyi (DB, tercihler) buluta taşır. Ek olarak `dataExtractionRules` (31+) / `fullBackupContent` (23–30) ile `downloads/` her iki yönde dışlanır.

---

## 5. İptal mekaniği — asıl mesele

### 5.1 Tasarım

**Zorunlu değişmez:** *Bir dosyanın var olması, oynatılabilirlik kararının girdisi değildir.* Karar yalnızca `channel_id` + allowlist + program penceresi + bütçe üzerinden verilir. Bu, ADR-0001'in indirme ayağıdır.

1. **`channel_id` indirme anında diske yazılır** (Room, `NOT NULL`). Oynatma anında ağdan yeniden türetilmez — çevrimdışıyken kanal kimliğini "doğrulamaya" çalışmak fail-closed gereği her şeyi reddetmek olurdu; bu da özelliği bozardı. İndirme anındaki kimlik, o an kapıdan geçmiş ve allowlist'te olan kimliktir; sonradan değişmez.
2. **Oynatma anında kapı:** `engine.decide(video, row.channelId)`. Allowlist yerel olduğu için **anında** etkilidir; "sonraki senkron" diye bir şey yok (senkron yok).
3. **Tazelik (staleness) asıl düşman.** `policy/Types.kt`'de `AllowList` bir **snapshot** (`Set<ChannelId>`). Uzun ömürlü bir `PolicyEngine` örneği allowlist değişikliğini **görmez** → kanal kaldırıldıktan sonra oynatma devam eder. Bu, "on next sync" hatasının process-içi versiyonudur. Çözüm: `AllowList`'i canlı bir sorguya çevirmek (`fun interface AllowListStore { fun contains(c: ChannelId): Boolean }`) veya uygulama ölçeğinde tek bir `PolicyEngine`'i `AtomicReference` arkasında tutup her politika yazımında yeniden kurmak + bir `policyRevision` akışı yayınlamak. `PolicyEngine` saf kalır; test, sahte ve **değiştirilebilir** bir store ile "aynı engine örneği üzerinden iptal görülür" değişmezini kanıtlar.
4. **Oynayan oturumu durdurmak:** `policyRevision` toplayıcısı + `Player.Listener` (`onMediaItemTransition`, `onPlaybackStateChanged`) → iptal edilen kanal oynuyorsa oturum durdurulur ve "izni geri alındı" ekranı gösterilir. Aynı toplayıcı **uçuştaki indirmeleri** de iptal eder ve `.part` dosyalarını siler; indirme bitmek üzereyken iptal gelirse `READY` yazılmaz.
5. **Silme değil, işaretleme (varsayılan).** Kanal kaldırılınca dosya **silinmez**: satır `REVOKED` olur, listede "izni geri alındı — oynatılamaz" olarak görünür, silme ayrı bir eylem. Kanal yeniden eklenirse aynı dosya **anında** yeniden oynar (yeniden indirme yok). Bu, `10-indirme-iptali-butce.md`'nin "temizlik davranışı tanımlı (oynatılamaz ve kullanıcıya görünür)" kriterini de karşılar.
   - **Silme-yalnız alternatifinin hatası:** silme bir güvenlik kontrolü değildir (kontrol kapıdır). Açık bir dosya tanıtıcısı üzerinden oynayan bir oturum, mux sırasında iptal, veya `.part`'ı final sanan bir yarış, "sildim ama hâlâ oynuyor" durumu üretir; ayrıca yanlışlıkla kaldırılan bir kanalın içeriği geri gelmez. Silme yalnızca **yer** politikasıdır.
   - **Tutma-yalnız alternatifinin hatası:** oynatma anında kapı yoksa dosya fiilen izindir (ADR-0001'in yasakladığı "indirme = muafiyet").

### 5.2 Ne gerçekten uygulanabilir, ne iyi niyet

| Vektör | Durum |
|---|---|
| Uygulama içi (liste, arama, bildirim, deep link, kuyruk geri yükleme) | **Uygulanabilir.** Tek çözümleme noktası + `MediaSourceFactory` kapısı; her yol aynı kapıdan geçer. |
| Dosya yöneticisi (depolama izinli) | API 30+: **erişemez** (Android 11 değişikliği). API 26–29: app-specific **harici** dizini okuyabilirdi → bu yüzden dahili dizin. Dahili dizin: erişemez. |
| "Tüm dosyalara erişim" veren dosya yöneticisi | **Erişemez** (doküman: diğer uygulamaların app-specific dizinlerine erişemez). |
| SAF / DocumentsUI | **Erişemez** (`Android/data` seçilemez). |
| USB MTP | **Görünmez** (yalnızca paylaşılan depolama). |
| `adb pull` | Root yoksa app-private dizin okunamaz. `adb shell run-as` yalnızca **debuggable** uygulamada; release debuggable olmamalı. |
| Root / açık bootloader / özel recovery | **Her şey biter.** Uygulanamaz. |
| Uygulamayı kaldırma | Dosyalar + DB silinir (`allowBackup=false` ile yedekten geri de gelmez). Uygulanabilir. |
| "Uygulama verilerini temizle" | Dosyalar + allowlist + bütçe silinir, uygulama ilk kuruluma döner. Bu **cihaz seviyesinde** bir kaçıştır: çocuk kendini ebeveyn olarak kurabilir. Spec "escape guard"ı v1 kapsamı dışı bıraktı; indirme tasarımı bunu kötüleştirmez ama **çözmez**. Açık soru olarak kayda geçsin. |
| Ekran kaydı | Her zaman mümkün; uygulanamaz. |
| Başka kullanıcı profili / konuk | Ayrı veri; konuk kendi kopyasını kurup yapılandırabilir. Cihaz seviyesi, kapsam dışı. |
| Dosyayı dışarı kopyalayıp VLC'de oynatmak | Kopyalama **mümkün olursa** (root/adb/eski Android'de harici dizin) MP4 her yerde oynar. **Uygulanamaz.** |

**Dürüst cümle:** garanti, *uygulamanın içinde ve uygulamanın dışa açtığı hiçbir yüzeyde* geçerlidir. Dosya sandbox'ın dışına çıktığında hiçbir istemci-taraflı tasarım izni geri alamaz. Kopyalanmış bir dosyayı başka oynatıcıda oynatmayı engelleyen **tek gerçek mekanizma at-rest şifrelemedir** (Keystore türevli AES-CTR + aralık-okuyabilen özel `DataSource`). Maliyeti: ~60–100 satır şifreleme katmanı, kilit ekranı değişiminde Keystore anahtarının geçersizleşme riski (tüm indirmeler oynanamaz hâle gelir), dışa aktarma/servis edilebilirlik kaybı. **v1'de önerilmez**; ileride ADR'lik bir karar olarak not edilir.

---

## 6. Çevrimdışı oynatma yolu

### 6.1 Doğru şekil

```kotlin
// :app — Media3'e giden tek kapı. Aynı fabrika hem çevrimiçi (iki uzak akış) hem çevrimdışı (tek dosya) yolu kurar.
class GatedMediaSourceFactory(
    private val resolver: MediaResolver,      // :gate — tek karar noktası
    private val remoteFactory: DataSource.Factory,   // HttpDataSource.Factory
    private val fileFactory: DataSource.Factory,     // FileDataSource.Factory
) : MediaSource.Factory {
    override fun createMediaSource(item: MediaItem): MediaSource {
        val uri = item.localConfiguration?.uri
            ?: throw IllegalArgumentException("localConfiguration yok")
        require(uri.scheme == "eytb") { "izinsiz şema: ${uri.scheme}" }   // fail-closed
        val video = VideoId(uri.lastPathSegment!!)

        // deny → ContentDenied fırlatır (GatedContentSource ile aynı sözleşme).
        // Uygulama her zaman indirmeyi tercih eder; indirme yoksa resolver uzak yolu döner.
        return when (val media = resolver.resolve(video, offlineFirst = true)) {
            is PlayableMedia.Local -> ProgressiveMediaSource.Factory(fileFactory)
                .createMediaSource(media.toMediaItem())
            is PlayableMedia.Remote -> MergingMediaSource(     // DASH MPD yok; çifti birleştir
                ProgressiveMediaSource.Factory(remoteFactory)
                    .createMediaSource(media.videoItem()),
                ProgressiveMediaSource.Factory(remoteFactory)
                    .createMediaSource(media.audioItem()),
            )
        }
    }
}
```

(`toMediaItem()` / `videoItem()` / `audioItem()` burada kısaltmadır: `MediaMetadata` başlık + süre, `Uri` ise ya dosya ya da googlevideo URL'i.)

- `MediaItem` URI'si **sentetik** (`eytb://video/<id>`). Mutlak dosya yolu asla `MediaItem`'a konmaz: yol, medya oturumunun kaydettiği state'e ve bildirime sızar; daha kötüsü, `MediaItem.fromFile(path)` çağrısı kapıyı tamamen atlayan ikinci bir oynatma yolu açar. Aynı kapı çevrimiçi yolu da kurar: elimizde DASH **MPD** yok, iki doğrudan URL var, bu yüzden çevrimiçi oynatma da `MergingMediaSource` ile kurulur (LibreTube çevrimiçi de böyle yapıyor: `OnlinePlayerService.kt:297`).
- **Çevrimdışıyken ağ yok garantisi:** `offlineFirst = true` iken yerel satır varsa resolver **yalnızca** `Local` ya da ret üretir; ret durumunda ağa düşmez (kanal zaten aynı, oradan da ret gelir — boşa istek olur). `http(s)` şeması fabrikaya hiç gelmez; ek savunma olarak `HttpDataSource`'ı `ResolvingDataSource.Factory` ile yalnızca çevrimiçi çözümlemede kullanmak.
- **`MediaSession` uyumu:** `MediaSession`/`MediaController` `MediaItem` ile çalışmaya devam eder (bildirimden çalma, arka plan sesi — hikâye 18). Süreç öldükten sonra oturum kuyruğu geri yüklediğinde `MediaItem` yeniden factory'ye gelir → **kapı yeniden çalışır**. İptal edilmiş içerik bildirimden açılamaz.
- **Bütçe:** aynı `PolicyEngine.recordWatch()`; kaynak fark etmez. `Player.Listener` + periyodik (ör. 15 s) raporlama; bütçe bittiğinde oynatma durur, "neden" mesajı gösterilir (ticket 08). Çevrimdışı yolda `TrustedClock` ağ gerektirmez.

### 6.2 Yasak anti-pattern: "yerel dosya kısayolu"

```kotlin
// YANLIŞ — mümkün olan en cazip hata
if (isDownloaded(videoId)) player.setMediaItem(MediaItem.fromFile(file))  // kapı yok
else player.setMediaItem(gated.streams(videoId).toMediaItem())
```

Bu, ADR-0001'in "liste render'ında filtreleme" hatasının indirme tarafındaki ikizidir: karar, içerik yolunun *yanında* verilir; ikinci bir yol doğduğu anda tek denetim noktası ölür. Ek olarak `GatedContentSource.streams()` bu iş için **kullanılamaz**: çağrı, karardan önce `delegate.streams(video)`'yu (yani ağı) çalıştırır — çevrimdışıyken patlar, çevrimiçiyken gereksiz çıkarım yapar. Bu yüzden çevrimdışı çözümleme `:gate`'e **ayrı bir arayüz** olarak eklenir:

```kotlin
// :gate — Android'siz, saf
sealed interface PlayableMedia {
    data class Remote(val videoUrl: String, val audioUrl: String, val durationSeconds: Long) : PlayableMedia
    data class Local(val path: String, val durationSeconds: Long) : PlayableMedia
}

interface MediaResolver {
    fun resolve(video: VideoId, offlineFirst: Boolean): PlayableMedia   // deny → ContentDenied
}
```

`GatedMediaResolver(remote: ContentSource, local: LocalLibrary, engine: PolicyEngine)`:
- `offlineFirst && local.has(video)` → satırdaki `channelId` ile `engine.decide` → `Local` ya da `ContentDenied`.
- aksi hâlde `remote.streams(video)` → `engine.decide(video, streams.channelId)` → `Remote` ya da `ContentDenied`.
- Yerel satır var ama dosya yok → dosya "yetki" sayılmadığı gibi "engel" de sayılmaz: çevrimiçiyse ağa, çevrimdışıysa `Denied(UNDECIDABLE)`'a düşer.
- Karar verilemeyen her durum (bozuk DB, okunamayan allowlist, boş `channelId`) → `Denied`.

---

## eytb için öneri

**Hat.** İndirme, kullanıcının videoyu indirme dokunuşuyla başlar; her şeyden önce `streams(video)` **kapıdan** geçer (ticket 09'un "yalnızca allowlist'teki kanallar" kriteri, ayrı bir kontrolle değil, mevcut gate decorator'ıyla karşılanır). O çözümlemeden **mp4/avc1 + mp4/aac** çifti seçilir; seçim `(height, mime, codec)` üçlüsüne göre yapılır, `webm` çifti asla karıştırılmaz. Room'a `QUEUED` satırı yazılır (`video_id`, `channel_id NOT NULL`, `title`, `duration_s`, `quality`, `file_name`, `bytes`, `state`, `created_at`, `completed_at`, `revoked_at`, `error`, `attempt`). Servis açılır, iki `.part` dosyası sırayla (veya iki paralel akışla) `Range` ile indirilir; her chunk'ta iptal bayrağı, politika revizyonu ve disk alanı kontrol edilir. İkisi de tamamlanınca aynı servis `MUXING`'e geçer, `Transformer` ile transmux eder, çıktıyı aynı dizinde `.mp4.part` olarak yazar, `fsync` + `rename` ile `<id>.mp4` yapar, `.part`'ları siler, satırı `READY` yapar. Hata herhangi bir aşamada olursa satır `FAILED` + `error`; kullanıcıya "yeniden dene". Açılışta `.tmp/` GC ve `DOWNLOADING/MUXING` satırlarını `QUEUED`'a çekme (resume) yapılır.

**Servis.** Tek `DownloadService` (kendi yazdığımız, `LifecycleService` veya düz `Service` + coroutine scope), `dataSync` tipi, `startForeground` ilk chunk'tan önce. Bildirim: video bazlı yüzde (iki track'in `Content-Length` toplamı üzerinden), mux'ta "birleştiriliyor…". İptal aksiyonu bildirimden. `onTimeout` → durumu kalıcılaştır, `stopSelf`. Servis, kotlin `SupervisorJob` + tek `HandlerThread` looper'ı ile hem indirmeyi hem `Transformer`'ı taşır; `Transformer` için ayrı servis yok.

**Depolama.** `files/downloads/` (dahili). `.tmp/` alt dizini; `rename` aynı volume'de. `allowBackup=false` + `dataExtractionRules` ile yedek dışı. `StatFs` ile indirme öncesi 2× tahmin kontrolü; dolduğunda başlatmama ve silinebilir liste. Ebeveyn modunda üst sınır (varsayılan 5 GB) ve "izleneni otomatik sil" anahtarı.

**İptal denetiminin yeri (üç halka + bir kapı):**
1. `:gate` — `GatedMediaResolver.resolve()`, `PlayableMedia`'nın **tek üreticisi**. JVM testi burada: değiştirilebilir allowlist ile "kaldır → aynı engine → ret".
2. `:app` — `GatedMediaSourceFactory.createMediaSource()`: `MediaSession`'ın geri yüklediği `MediaItem` dahil her çözümlemede ikinci kontrol; `eytb://` dışındaki her şema reddedilir (fail-closed).
3. Oynatıcı — `policyRevision` + `Player.Listener`: oynayan oturumu anında durdurur; uçuştaki indirmeleri iptal eder.
4. İndirme kuyruğu — `enqueue` anında kapı; ayrıca her chunk'ta revizyon kontrolü (indirme sürerken kanal kaldırılırsa o dosya `READY` olmaz).

**Test seam'leri.** Saf/JVM: `PolicyEngine` + değiştirilebilir `AllowListStore`; `GatedMediaResolver` (sahte remote + sahte local, "ret durumunda path üretilmez" değişmezi); `DownloadPlanner` (süre + bitrate + boş alan → plan/ret, ENOSPC senaryosu); `RangeDownloader` (sahte HTTP: 206, 403→refresh, kısa yanıt, iptal). Enstrümanlı (tek sefer): gerçek bir YouTube videosunun 720p çiftini indir + mux et + aynı dosyayı uçak modunda oynat + kanal kaldırılınca oynatmanın durduğunu gör.

---

## Açık sorular

1. **Cihaz ölçümü yok.** Transmux süresi (15 s mi 60 s mi?) ve A/V senkronu, referans tablette ölçülmeli. Ölçüm protokolü §1.1'de. Bu yapılmadan ticket kapatılmamalı.
2. **itag seçimi.** 720p için itag 136/398 ikisi de görüldü; 1080p'de 137/399; hangi `height` eşlemesi hangi mime'ı verecek garanti değil. Seçim tablosu + "mp4 yoksa 480p'ye düş" politikası gerekli. Ayrıca **HDR itag'leri** (av01/hdr) seçilirse transmux renk sorunu doğurur — SDR filtrele.
3. **URL ömrü.** `expire` parametresinin gerçek penceresi ölçülmedi. 6 saatlik bir duraktan sonra resume 403 alacak; "yeniden çöz + Range ile devam" yolu test edilmeli.
4. **Politika tazeliği.** `AllowList`'in canlı sorguya çevrilmesi `:policy` API'sini değiştirir; ADR-0001'in test stratejisini bozmadan yapılabilir mi? (Öneri: `fun interface` + mevcut `Set` implementasyonunu fabrika olarak tutmak.)
5. **`mediaProcessing`'e geçiş.** Çalışırken FGS tipi değiştirmek cihazda doğrulanmadı; gerekirse tek servis + iki tip denenir.
6. **Bütçe semantiği.** İndirme *süresi* bütçe tüketmiyor (izleme tüketiyor) varsayımı ürün sahibiyle teyit edilmeli. İndirme sırasında bütçe biterse ne olur? (Öneri: indirme devam eder, oynatma reddedilir.)
7. **"Verileri temizle" kaçışı.** Çocuk uygulama verisini silip kendini ebeveyn olarak kurabilir. v1 kapsam dışı; en azından ebeveyne "kurulum PIN'i" notunda söylenmeli.
8. **Revoked dosya davranışı.** Dosya adı `.revoked`'a çevrilsin mi (kaza ile oynatmayı zorlaştırır, geri alınabilir)? Bedava ama yeni bir durum; karar verilmeli.
9. **At-rest şifreleme.** Yalnızca sandbox dışına çıkan kopyayı durdurur; Keystore geçersizleşme riski var. Ayrı ADR.
10. **JitPack kırılganlığı.** Bugün (2026-12-12 ~15:15) `jitpack.io` bazı artifact isteklerine `401 / "Repo not found or no token provided"` döndü; spike bir saat önce aynı jar'ları indirebilmişti. Sebep büyük olasılıkla hız sınırı (unverified). Günlük canary CI'ı bu yüzden kırılgan; jar'ları cache'lemek/mirror'lamak gerekebilir.

---

## Manifest kontrol listesi

**İzinler**

| izin | neden | not |
|---|---|---|
| `INTERNET` | extractor + indirme | — |
| `ACCESS_NETWORK_STATE` | indirme şartları / çevrimiçi-çevrimdışı | opsiyonel ama önerilir |
| `FOREGROUND_SERVICE` | her FGS | API 28+ |
| `FOREGROUND_SERVICE_DATA_SYNC` | indirme + mux (v1) | API 34+ |
| `FOREGROUND_SERVICE_MEDIA_PROCESSING` | yalnızca §3.4 varyantı | API 35+ |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | oynatma servisi | ticket 07 |
| `POST_NOTIFICATIONS` | FGS bildirimi | API 33+, **runtime**; ebeveyn kurulumunda iste |

**Eklenmeyecekler:** `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `RECEIVE_BOOT_COMPLETED` (dataSync boot yasağı), `WAKE_LOCK` (gerekmiyor).

**Servisler**

```xml
<service android:name=".download.DownloadService"
         android:exported="false"
         android:foregroundServiceType="dataSync"/>
<!-- mediaProcessing varyantı seçilirse: android:foregroundServiceType="dataSync|mediaProcessing" -->

<service android:name=".playback.PlaybackService"
         android:exported="false"
         android:foregroundServiceType="mediaPlayback">
    <!-- exported=false: dış kontrol yüzeyi yok = bypass yüzeyi yok. Bedeli: Android Auto / dış asistan kontrolü yok. -->
    <intent-filter>
        <action android:name="androidx.media3.session.MediaSessionService"/>
    </intent-filter>
</service>
```

**Uygulama seviyesi**

- `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"` (31+), `android:fullBackupContent="@xml/backup_rules"` (23–30): `downloads/` her iki yönde de dışlanır.
- `android:usesCleartextTraffic="false"`: googlevideo https; düz http'ye sessiz düşüş olmasın.
- **Yok:** `FileProvider`, `ACTION_VIEW`/paylaşım intent'leri, ihracatlı `BroadcastReceiver`'lar. Bildirim aksiyonları `PendingIntent.getService` ile.
- Release build `debuggable=false` (AGP varsayılanı) — `run-as` ile dosya çekmeyi engelleyen tek şey budur.
- Media3 modülleri tek sürümde pinlenir (`1.11.1`): `media3-exoplayer`, `media3-datasource`, `media3-transformer`, `media3-muxer`, `media3-session`, `media3-ui`. `media3-exoplayer-dash` gerekmez (MPD yok; iki doğrudan akış `MergingMediaSource` ile birleşir).

---

## Kaynaklar

**Media3 (1.11.1 sources jar; yollar `androidx/media3/…`)**
`transformer/Composition.java:145-193` (transmux bayrakları) · `transformer/TransformerUtil.java:92-103,144-155` (çok-sequence → varsayılan transcode) · `transformer/Transformer.java:830-836,453-464` (watchdog), `:1025-1044` (`start(Composition, path)` sözleşmesi) · `transformer/EncodedSampleExporter.java` (decoder'sız yol) · `transformer/InAppMp4Muxer.java:36-50,116-123` · `transformer/DefaultMuxer.java:32-76` · `muxer/Mp4Muxer.java:316-329,397-417` · `extractor/DefaultExtractorsFactory.java` (MP4 → önce `FragmentedMp4Extractor`) · `extractor/mp4/FragmentedMp4Extractor.java:490-494,771-785` (sniff + sidx) · `extractor/mp4/Sniffer.java:40-62,84-101,253-262` · `datasource/cache/SimpleCache.java:46-53,63` · `datasource/cache/SimpleCacheSpan.java:33-39` · `offline/DownloadManager.java:152-155,214-248,454-466,1390-1392` · `offline/DefaultDownloadIndex.java` (TABLE_SCHEMA) · `offline/DownloadService.java:59,600-603,699-707,927-940` · `offline/ProgressiveDownloader.java:41-66` · `offline/DefaultDownloaderFactory.java` · `offline/DownloadNotificationHelper.java:64` · `source/DefaultMediaSourceFactory.java` (`createMediaSource`) · `offline/Download.java:71-89`.

**Android dokümanları**
[FGS timeouts](https://developer.android.com/develop/background-work/services/fgs/timeout) · [FGS types](https://developer.android.com/develop/background-work/services/fgs/service-types) · [FGS types required (14)](https://developer.android.com/about/versions/14/changes/fgs-types-required) · [Android 15 FGS değişiklikleri](https://developer.android.com/about/versions/15/behavior-changes-15) · [App-specific storage](https://developer.android.com/training/data-storage/app-specific) · [Android 11 storage](https://developer.android.com/about/versions/11/privacy/storage) · [Manage all files](https://developer.android.com/training/data-storage/manage-all-files) · [Auto Backup](https://developer.android.com/identity/data/autobackup) · [Android 10 W^X](https://developer.android.com/about/versions/10/behavior-changes-10) · [Downloading media (Media3)](https://developer.android.com/media/media3/exoplayer/downloading-media).

**Referans istemciler (`references/`)**
LibreTube: `services/OfflinePlayerService.kt:145-193` (MergingMediaSource ile çevrimdışı oynatma), `services/OnlinePlayerService.kt:297` (çevrimiçi de merge), `util/MediaExporter.kt:31-38` (Transformer, bayraksız), `ui/dialogs/DownloadExportDialog.kt:37-66` (mux yalnızca dışa aktarmada), `repo/RawByteStreamDownloadProvider.kt:32-63,74-78,107` (Range resume), `db/obj/DownloadItem.kt:11-42`, `AndroidManifest.xml:16-20,405-408`, `gradle/libs.versions.toml:26` (media3 1.9.2). NewPipe: `streams/Mp4FromDashWriter.java:19,53,78,97,146`, `streams/Mp4DashReader.java:45,193-244`, `giga/postprocessing/Mp4FromDashMuxer.java:18-25`, `giga/service/DownloadManagerService.java:338`, `AndroidManifest.xml:139-140`, `download/DownloadDialog.java:1069`; `giga` paketi 28 dosya / 6.739 satır. Flow: kendi indiricisi + WorkManager (`data/video/storage/DownloadPlacement.kt`). WizeStream: `download/offline/OfflineLibrary.kt:22-44` (retention kuralları / playback bayrağı).
