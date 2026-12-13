# Yaşam döngüsü ve servis — parite denetimi

**Anlık görüntü:** `HEAD = 26d4e0d` + **başka bir ajanın eşzamanlı düzenlediği** çalışma ağacı
(kalite seçimi + altyazı işi: `Playback.kt`, `PlaybackService.kt`, `EytbPlayerScreen.kt` —
denetim sırasında `PlaybackService.kt` 987 → 990 satıra çıktı, satırlar 3 kaydı). Satır numaraları
**2026-12-13 14:40'ta** okunan hâle aittir; kayma olursa **fonksiyon adları** (ör.
`recordResume`, `onStartCommand`, `ACTION_STOP` dalı) çapa olarak kullanılmalı.
`EytbApplication.kt`, `MainActivity.kt`, `EytbRoot.kt`, `AppContainer.kt`, `PlaybackQueue.kt`,
`WatchStore.kt`, `WatchProgress.kt` bu sırada değişmedi.
Denetim **salt-okunur**: derleme yok, cihaz yok, adb yok.

Bizim taraf: `app/src/main/kotlin/dev/eytb/EytbApplication.kt`,
`app/src/main/kotlin/dev/eytb/MainActivity.kt`,
`playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt` (+ servis yüzeyi olduğu için
`Playback.kt`, `PlaybackRuntime.kt`, `AppContainer.kt`'nin yaşam döngüsü bloğu).
Upstream: `references/libretube/.../services/**`, `references/newpipe/.../player/PlayerService.java`,
`references/flow/.../service/**`.

Media3 1.11.1 davranışı gradle önbelleğindeki `media3-session-1.11.1.aar` /
`media3-exoplayer-1.11.1.aar` bytecode'undan okundu (kaynak jar önbellekte yok); dayanak satırları
bulguların içinde yazılı.

Odak: döndürme · arka plan · görev kaldırma · süreç ölümü · servis başlatma/durdurma ·
ön plan bildirimi · kulaklık olayları · ses odağı.

---

## 1. Görev listesinden silme (swipe) servis tarafında hiç ele alınmıyor · ORTA

- **biz:** `app/src/main/kotlin/dev/eytb/EytbApplication.kt:53-59` — `ProcessLifecycleOwner`
  `onStop`'unda `container.onForegroundChanged(false)` + `stopPlaybackIfBackgroundDisallowed()`;
  `app/src/main/kotlin/dev/eytb/AppContainer.kt:579-587` — tek durdurma yolu
  `context.startService(Intent(…).setAction(ACTION_STOP))` ve **`runCatching` içinde**, yani
  çağrı reddedilirse/istisna atarsa geriye hiçbir şey kalmıyor. `PlaybackService.kt`'te
  `onTaskRemoved` **override edilmemiş** (dosyada tek geçtiği yer yok); temizlik yalnız
  `PlaybackService.kt:723-734` (`onStartCommand` → ACTION_STOP) ve `:499-511` (özel komut).
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/service/Media3MusicService.kt:1580-1601`
  — yorumu birebir: *"Without this override Android calls stopSelf() via the default
  onTaskRemoved"*; karar fonksiyonu
  `references/flow/app/src/main/java/io/github/aedev/flow/service/TaskRemovalPolicy.kt:8-35`
  (`keepsPlayingOnTaskRemoved` — swipe'ta ne olacağı **saf fonksiyon**);
  `references/flow/app/src/main/java/io/github/aedev/flow/service/VideoPlayerService.kt:121-147`
  aynı işi video tarafında yapıyor (PiP'te `requestDismiss()` + `stop()` + `stopSelf()`).
  `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:526-531`
  (`onTaskRemoved` → `onDestroy()`), `references/newpipe/app/src/main/java/org/schabi/newpipe/player/PlayerService.java:195-204`
  (`onTaskRemoved` → `onDestroy()` + `Runtime.halt(0)`).
- **Media3'ün kendi varsayılanı (bytecode, `media3-session-1.11.1`):**
  `MediaSessionService.onTaskRemoved` = `if (isPlaybackOngoing() && isAnySessionPlaying()) return;
  pauseAllPlayersAndStopSelf();` — yani **önplanda çalan** bir servisi swipe hiç durdurmuyor.
  Bizim durdurma yolumuz ise `ProcessLifecycleOwner`'ın `ON_STOP` kenarı ve o kenar
  `lifecycle-process-2.8.7` bytecode'unda `TIMEOUT_MS = 700` ile `handler.postDelayed(...)`
  üzerinden geliyor.
- **fark:** Sesin durması, servisin göremediği bir uygulama yaşam döngüsü kenarına ve sessizce
  yutulan bir `startService`'e bağlı; üç upstream de kararı servisin içinde, olayın kendisinde
  veriyor.
- **öneri:** `onTaskRemoved`'ı ACTION_STOP'un **aynı** temizliğiyle override et (kopya:
  `VideoPlayerService.kt:121-147` gövdesi + karar için `TaskRemovalPolicy.kt:8-35`); arka planda
  oynatma kapalıyken Media3'ün `pauseAllPlayersAndStopSelf()`'ini de çağırmak yerine tek bir
  `stopBecauseOfPolicy()` fonksiyonunda birleştir.

## 2. Çıkışta "kaldığı yer" konumu, durdurma + medya boşaltmadan **sonra** yazılıyor · ORTA

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:499-511` — ACTION_STOP
  sırası: `prepareGeneration++` → `stopWatchWrites()` → `player?.stop()` → `player?.clearMediaItems()`
  → `stopForeground` → `stopSelf()`; **`recordResume()` çağrılmıyor**.
  `:723-734` (`onStartCommand` üzerinden gelen ACTION_STOP) aynı sırayı tekrarlıyor.
  `:232-235` — `onDestroy` `recordResume()`'u **boşaltmadan sonra** çağırıyor.
  `:912-933` — `recordResume()` yalnız `playbackState == STATE_ENDED` durumunu koruyor ve
  `positionMs = exoPlayer.currentPosition` değerini olduğu gibi yazıyor (0/IDLE filtresi yok);
  arayüzdeki karşılığı `WatchStore.positionOf` (`WatchStore.kt:97-100`) ve
  `ContinueWatchingRule.canContinue` (`WatchProgress.kt:65-80`).
- **upstream:** `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:493-522`
  — `handler.postDelayed(50) { saveWatchPosition() … exoPlayer.stop() … exoPlayer.release() …
  ServiceCompat.stopForeground(…) }`: konum, durdurmadan **önce** yazılıyor (satır 500 vs 506-509).
  `references/libretube/app/src/main/java/com/github/libretube/helpers/PlayerHelper.kt:834-837`
  — `if (player.duration == C.TIME_UNSET || player.currentPosition in listOf(0L, C.TIME_UNSET)) return`:
  **0 konumu yazılmıyor**. `references/newpipe/app/src/main/java/org/schabi/newpipe/player/Player.java:697-706`
  — `saveStreamProgressState()` (satır 702) → `setRecovery()` → `destroyPlayer()` (satır 706, içinde
  `stop()` + `release()`); `Player.java:1892-1899` ayrıca "kuyruk indeksi ile oynatıcı indeksi
  uyuşmuyorsa kaydetme" koruması. `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/player/effects/WatchProgressSaveEffect.kt:113-118`
  — `playerPositionFor(..., playerIdle, ...) = position.takeIf { playerVideoId == videoId && !playerIdle }`;
  KDoc'u sonucu adıyla yazıyor: *"A player that was stopped … saving that would wipe the progress
  this video already has."*
- **fark:** Üç upstream de konumu **durdurmadan önce** okuyup yazıyor ve boş/IDLE oynatıcıdan gelen
  değeri reddediyor; bizde son yazma, `stop()` + `clearMediaItems()` tamamlandıktan sonra çalışıyor.
- **öneri:** `recordResume()`'u ACTION_STOP / `onStartCommand` STOP yolunun en başına al ve
  `recordResume`'a `positionMs == 0L || playbackState == Player.STATE_IDLE → return` guard'ı ekle
  (kopya: `PlayerHelper.kt:834-837`; sıralama için `AbstractPlayerService.kt:496-509`).

> **Neden "kritik" değil:** Media3'ün `clearMediaItems()` sonrası `getCurrentPosition()` için ne
> döndüreceği kaynak jar'ı olmadan kesinleştirilemedi; bytecode iki ayrı yola işaret ediyor
> (`maskWindowPositionMsOrGetPeriodPositionUs` masking'i saklıyor, `handlePlaybackInfo` zaman çizelgesi
> boşalırken masking'i 0'a çekiyor). Bu yüzden bulgu "konum kesin 0 yazılıyor" değil,
> **"son yazma tanımsız bir sıraya bağlı ve upstream bu sıraya hiç güvenmiyor"** olarak raporlandı.
> Doğrulaması tek ölçüm: videoyu yarıda bırak, çık, `history` satırındaki `positionMs`'e bak.

## 3. Kuyrukta "sonraki" hiçbir yüzeyden çalışmıyor: bildirim, kulaklık tuşu, oturum komutu · ORTA

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:389-394` — her kuyruk
  öğesi ayrı ayrı `setMediaSource(...)` ile kuruluyor, yani oynatıcıda **tek** medya öğesi var;
  `:701-710` — `advanceQueue()` yalnız `PlayerListener.onPlaybackStateChanged(STATE_ENDED)`'dan
  çağrılıyor (`:755-796`); `onMediaButtonEvent` override edilmemiş, `ForwardingPlayer` yok, yani
  `seekToNext()/seekToPrevious()` ilerletinilecek bir şey bulamıyor.
  `playback/src/main/kotlin/dev/eytb/playback/PlaybackQueue.kt:49-59` — kuyruk **yalnız ileri**
  gidiyor (`advance()`; geri API'si yok).
- **upstream:** `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:460-491`
  — `onMediaButtonEvent`: `KEYCODE_MEDIA_NEXT/PREVIOUS/REWIND/FAST_FORWARD/STOP` →
  `handlePlayerAction(...)`; `:534-575` — `MediaSessionForwarder : ForwardingPlayer(player)`
  `hasNextMediaItem()`/`hasPreviousMediaItem()`/`seekToNext()`/`seekToPrevious()` override ediyor ve
  `COMMAND_SEEK_TO_NEXT/PREVIOUS`'ı `getAvailableCommands()` + `isCommandAvailable()` ile **ilan
  ediyor** (bildirim düğmeleri bu ilandan doğuyor). `references/newpipe/app/src/main/java/org/schabi/newpipe/player/PlayerService.java:143-147`
  — medya tuşu niyetini `MediaSessionPlayerUi.handleMediaButtonIntent(intent)`'e devrediyor.
- **fark:** Kuyruk yalnız videonun kendiliğinden bitmesiyle ilerliyor; kullanıcı listedeki 2. videoyu
  atlamak için sonuna kadar izlemek zorunda.
- **öneri:** Oynatıcıyı `ForwardingPlayer` ile sarıp `seekToNext/seekToPrevious` → `advanceQueue()`'ya
  bağla ve `COMMAND_SEEK_TO_NEXT`'i ilan et (kopya: `AbstractPlayerService.kt:534-575`), medya tuşu
  için `onMediaButtonEvent` (`:460-491`). Geri tuşu için `PlaybackQueue`'ya `hasPrev()/retreat()`
  gerekir — bu bizim tarafımızda yeni API.

## 4. `onDestroy` ön plan bildirimini bırakmıyor · KÜÇÜK

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:232-254` — `onDestroy`:
  `recordResume()` → `installStopHook(null)` → üç `publish*` → `session?.release()` → `player?.release()`
  → `ioExecutor.shutdownNow()`; **`stopForeground` yok**. Bildirim yalnız ACTION_STOP yollarında
  (`:509`, `:728`) kaldırılıyor.
- **upstream:** `references/newpipe/app/src/main/java/org/schabi/newpipe/player/PlayerService.java:220-236`
  — `cleanup()`: *"Should already be handled by … but let's make sure that the foreground service is
  stopped"* → `ServiceCompat.stopForeground(this, STOP_FOREGROUND_REMOVE)`;
  `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:518`
  — aynı çağrı `onDestroy` içinde.
- **fark:** `stopSelf()`/sistem kaynaklı her ölüm yolu (ör. Media3'ün varsayılan
  `onTaskRemoved → pauseAllPlayersAndStopSelf()`'i, `ACTION_STOP` dışı bir durdurma) bildirimi
  sahipsiz bırakıyor; iki upstream "her ihtimale karşı" temizliği `onDestroy`'a koyuyor.
- **öneri:** `onDestroy`'un ilk satırlarına `stopForeground(STOP_FOREGROUND_REMOVE)` ekle
  (kopya: `PlayerService.java:220-236`).

## 5. `configChanges` dışındaki yapılandırma değişimi oynatmayı kesip gezinmeyi sıfırlıyor · KÜÇÜK

- **biz:** `app/src/main/AndroidManifest.xml:32` — `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode"`;
  listede `fontScale`, `density`, `locale`, `layoutDirection` **yok** → bu değişimlerde etkinlik
  yeniden kurulur. `app/src/main/kotlin/dev/eytb/EytbRoot.kt:186` — `var screen: Screen by remember { … }`
  (kalıcı değil; hemen altındaki `:191` **`rememberSaveable`** ve yorumu "döndürmede seçim ekranı geri
  gelmez" diyor, yani fark bilinçli ama sonucu yazılmamış). `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:214-222`
  — `DisposableEffect(Unit) { … onDispose { connection.stopAndRelease(context) } }`, yani ekranın
  kompozisyondan çıkması **sesi durduruyor**.
- **upstream:** `references/libretube/app/src/main/java/com/github/libretube/services/AbstractPlayerService.kt:425-437`
  — döndürme sırasında oturumun iki kez kurulması ihtimalini ayrıca ele alıyorlar, çünkü oynatıcı
  serviste yaşıyor ve yeniden kurulumdan etkilenmiyor; kayıp yalnız arayüz tarafında.
- **fark:** Bizde yeniden kurulum (a) sesi durduruyor, (b) rotayı İzle sekmesine döndürüyor; upstream'de
  aynı olay yalnız arayüzü tazeliyor.
- **öneri:** `screen` için bir `Saver` yaz (veya `Screen`'i `Parcelable` yapıp `rememberSaveable`
  kullan) ve `configChanges`'e `density|fontScale|locale|layoutDirection` ekle — kopyalanacak upstream
  bloğu yok, karar bizim mimarimizin sonucu.

---

## Meşru sapmalar (bulgu değil)

- **"Uygulamadan çıkınca ses durur" ürün kararı** (`EytbApplication.kt:53-59`,
  `Playback.kt:159-181`, `PlaybackService.kt:744-747`'teki `onUpdateNotification` erken dönüşü).
  Üç upstream de arka planda/PiP'te devam eder: LibreTube `onTaskRemoved` → `onDestroy()` ama
  oynatıcı `onStop`'ta durmaz; NewPipe `onTaskRemoved` içinde video oynatıcı seçiliyse
  `Runtime.halt(0)`; Flow swipe davranışını ayara bağlar (`TaskRemovalPolicy.kt:8-35`). Bu bir ADR
  değil, ürün kararı — ama **bedeli** bulgu #1 ve #4'te.
- **`setWakeMode` / `WAKE_LOCK` yok** (`playback/src/main/AndroidManifest.xml:5-8` bunu açıkça
  yazıyor): LibreTube `AbstractPlayerService.kt:419`, NewPipe `Player.java:638`, Flow
  `Media3MusicService.kt:617` uyanık tutmayı açıyor. Arka plan oynatma kapalıyken gereksiz; gün
  geldiğinde (`backgroundPlaybackAllowed`) ekran kapalıyken tampon tükenmesi olarak geri döner.
- **Ses odağı ve kulaklık olayları upstream ile aynı** (`PlaybackService.kt:166-184` ↔
  `Player.java:638-647`, `Media3MusicService.kt:613-617`): `USAGE_MEDIA` + `handleAudioFocus=true`
  + `setHandleAudioBecomingNoisy(true)`. Tek fark `AUDIO_CONTENT_TYPE_MOVIE` (bizde) /
  `AUDIO_CONTENT_TYPE_MUSIC` (onlarda) — odak davranışı değişmiyor.
- **Döndürme `configChanges` ile bastırılıyor** (`AndroidManifest.xml:32`): upstream oynatıcıyı
  serviste tuttuğu için yeniden kurulum zaten gerekmiyor; bizim ekran `remember` ile state tuttuğu
  için tutarlı bir tercih. Liste eksikliği bulgu #5'te.
- **`onGetSession` her denetleyiciye oturum veriyor** (`PlaybackService.kt:227`): manifest
  `exported="false"` (`playback/src/main/AndroidManifest.xml:28-38`), yani dış uygulama bağlanamıyor.
  Flow'un `declinesMediaButtonStart` koruması (`service/MediaButtonStart.kt:18-45`) bizde **gerekmiyor**:
  `MediaButtonReceiver` ne bizim manifestte ne `media3-session-1.11.1`'in manifestinde bildirilmiş,
  yani "medya tuşu → `startForegroundService` → `startForeground` çağrılmadı → süreç öldürüldü"
  zinciri hiç açılmıyor (Flow #1309).
- **`PlaybackService` süreç ölümünden sonra "boş servis" bırakmıyor**: tek `startService` çağrısı
  ACTION_STOP yolu ve o yol `START_NOT_STICKY` dönüyor (`:730`); Media3'ün `startForegroundService`'i
  hiç kullanılmıyor. NewPipe'ın "işe yaramaz niyet" koruması (`PlayerService.java:160-171`) bu
  yüzden bizde tetiklenmiyor.

---

## Kopyalanabilir kod blokları

| Upstream aralık | Ne veriyor | Nereye |
|---|---|---|
| `references/libretube/.../services/AbstractPlayerService.kt:493-522` | `onDestroy` sırası: konumu yaz → `stop`/`release` → `stopForeground` → `stopSelf` (50 ms gecikmeyle, denetleyici yarışı için) | bulgu #2 + #4 — `PlaybackService.onDestroy` |
| `references/libretube/.../helpers/PlayerHelper.kt:834-837` | "0 / `TIME_UNSET` konumu yazma" guard'ı | bulgu #2 — `recordResume` |
| `references/libretube/.../services/AbstractPlayerService.kt:534-575` | `ForwardingPlayer` ile kuyruk için next/prev ilanı | bulgu #3 — `PlaybackService.onCreate` |
| `references/libretube/.../services/AbstractPlayerService.kt:460-491` | medya tuşu → eylem eşlemesi (`onMediaButtonEvent`) | bulgu #3 — `PlaybackService.SessionCallback` |
| `references/flow/.../service/VideoPlayerService.kt:121-147` + `.../service/TaskRemovalPolicy.kt:8-35` | görev kaldırma kararı (saf fonksiyon) + temizlik | bulgu #1 — `PlaybackService.onTaskRemoved` |
| `references/newpipe/.../player/PlayerService.java:220-236` | "her ihtimale karşı" `stopForeground` | bulgu #4 — `PlaybackService.onDestroy` |
| `references/flow/.../ui/screens/player/effects/WatchProgressSaveEffect.kt:100-118` | IDLE oynatıcıdan konum okumama (`playerPositionFor`) | bulgu #2 — `recordResume` |

---

## Kapsam — neye bakmadım / doğrulayamadığım

- **Bulgu #2'nin kesin sonucu ölçülmedi.** Media3 kaynak jar'ı önbellekte yok; `clearMediaItems()`
  sonrası `getCurrentPosition()`'ın 0 mı yoksa maskelenmiş konum mu döndürdüğünü bytecode'dan
  kesinleştiremedim (iki farklı yol var). Cihaz/`logcat` yasak olduğu için yeniden üretim de yok.
- **Hiçbir bulgu cihazda yeniden üretilmedi**: derleme, `adb`, `dumpsys`, `screencap` yok; kanıt
  yalnız kod + upstream + Media3 bytecode.
- **Kuyruk hazırlamasında nesil koruması** ve **`applyResolution`'un her zaman `playWhenReady = true`
  yazması** `docs/parity/player-core.md` §2 ve §3'te zaten raporlandı; burada **tekrarlanmadı**
  (aynı satırlar, ayrı denetim).
- **Bütçe/süpervizör yolu** (`SessionAccountant`, `PlaybackEnforcer`, `SessionSupervisor`,
  `EytbApplication.onStop`'taki `onProcessStop`/`flushNow`) bu alanın dışında bırakıldı — ayrı bir
  denetim (bütçe) konusu. Buradaki tek temas: `PlaybackRuntime.requestStop` servis yokken `false`
  dönüyor ve çağıran bu dönüşü okumuyor (`SessionSupervisor.kt:200`) — o alanın bulgusu.
- **İkinci ön plan servisi** `download/.../DownloadService.kt` incelenmedi (indirme alanı).
- **Android Auto / Bluetooth / `MediaBrowser`** yolu denenmedi: `exported="false"` olduğu için
  erişilemez kabul edildi, ama bir araç başlığı `MediaSessionService`'e sistem üzerinden bağlanırsa
  `onConnectAsync` her denetleyiciyi kabul ediyor (`PlaybackService.kt:433-475`) — politika
  gerektirmeyen bir genişleme noktası, ölçülmedi.
- **`configChanges` ile döndürmenin `PlayerView` yüzeyini gerçekten koruduğu** doğrulanmadı; yalnız
  manifest + `AndroidView` kurulumu (`EytbPlayerScreen.kt:688-712`) okundu.
- **Süreç ölümü sonrası** davranış yalnız kod üzerinden değerlendirildi (kilit fail-closed, rota
  `remember` olduğu için kaybolur); `onSaveInstanceState`/`savedInstanceState` kullanan bir yol
  aramadım — dosyalarda `rememberSaveable` yalnız `profileChosen` için var (`EytbRoot.kt:191`).
