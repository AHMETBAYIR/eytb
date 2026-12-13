# Handoff — ticket 31 wiring (uzun basma menüsü + indirme popup'ları)

Bu dosya **ana checkout'ta** (başka bir ajanın çalıştığı ağaç) uygulanacak yamayı yazar.
Worktree: `pi-agent-31-quick-actions-download`, base `7abeb8f`. Worktree'de yama **zaten
uygulandı**; burada neyin nereye gittiği ve neyin neden değiştiği var.

Tek cümle: iki popup Flow'dan **kod olarak** kopyalandı (`docs/ATTRIBUTION.md` ticket 31
tablosu); ana checkout yalnız dört çağrı yerini ve iki altyapı satırını ödünç alıyor.

---

## 1. `app/build.gradle.kts` — `:download` artık ürün yüzeyi

```diff
-    // İndirme hattı yalnızca debug APK'sına giriyor: …
-    debugImplementation(project(":download"))
+    // İndirme hattı: ticket 31 ile **ürün yüzeyi** oldu …
+    implementation(project(":download"))
```

Neden: indirme popup'ı `AppContainer.downloadPlan/downloadStatus/startDownload` üzerinden
`DownloadSpec`, `DownloadRuntime`, `DownloadService` tiplerini kullanıyor. `debugImplementation`
kalsaydı release varyantı **derlenmezdi**. Yan etki olumlu: `:download`'un kendi manifesti
(`FOREGROUND_SERVICE_DATA_SYNC`, `dataSync` servisi) artık release'e de birleşiyor — popup'ın
çalışması için gerekli olan şey tam olarak bu. Doğrulandı: `:app:assembleRelease` yeşil.

`app/src/debug/.../DownloadProbe.kt` dokunulmadı; probe kendi `DownloadRuntime.install`ını
yapmaya devam ediyor (debug kanıt ekranı ürün bağını geçici olarak ezer — bilinçli).

## 2. `app/src/main/kotlin/dev/eytb/AppContainer.kt` — yeni yüzey

Worktree'de uygulanmış hâli. Satır satır özet:

| Eklenen | Ne yapar |
|---|---|
| `import dev.eytb.download.*` (8 satır) | `AndroidDownloads`, `DownloadRuntime`, `DownloadService`, `DownloadSpec`, `HttpUrlRangeHttp`, `LocalLibrary`, `LocalPlaybackGate`, `TransformerTrackMuxer` |
| `import dev.eytb.policy.VideoId` | plan/durum/başlat imzaları için |
| `val downloads: LocalLibrary` | **tek** kütüphane örneği: kök `AndroidDownloads.root(context)`, `ensure()` + açılışta `sweep()` (yarım `.part` temizliği) |
| `installDownloads()` (init içinde, `supervisor.start()`ten önce) | `DownloadRuntime.install(Deps(content = content, …))` — `content` **kapılı** örnek (`GatedContentSource`), yani indirme oynatmanın kararından geçiyor (ADR-0001) |
| `fun downloadStatus(videoId): DownloadStatus` | `DownloadStatus.of(downloads.get(videoId))`. Dosya okur → **IO'da çağır** |
| `fun downloadPlan(videoId): DownloadSpec` | `DownloadRuntime.plan(videoId)` → `GatedContentSource.streams`. Kanal listede değilse `ContentDenied`. Ağ + extraction → **IO'da çağır** |
| `fun startDownload(videoId)` | `DownloadService.start(context, videoId)`; başlatma hatası yutulmaz, loglanır |

Yeni dosya: `app/src/main/kotlin/dev/eytb/DownloadStatus.kt` (43 satır) —
`DownloadState`'in arayüz karşılığı (`NONE/ACTIVE/READY/FAILED`). Eşleme **tek yerde**;
hâl eklendiğinde `when` eksik kalırsa derleyici uyarır.

Eğer ana checkout `AppContainer.kt`'yi başka bir ticket için değiştirdiyse: bu bloklar
birbirinden bağımsız, `init { }` içine tek satır `installDownloads()` ve alanlar sınıf
gövdesine eklenir. Çakışma varsa `downloads`/`installDownloads`/üç metot aynen taşınır.

## 3. `app/src/main/kotlin/dev/eytb/EytbChrome.kt` — geri oku + geri tuşu

Kanal sayfası (aşağıda §4) için. `EytbTopBar` ve `EytbScreenScaffold`a `onBack: (() -> Unit)? = null`:

```diff
 fun EytbTopBar(
     title: String,
     actions: @Composable RowScope.() -> Unit = {},
+    onBack: (() -> Unit)? = null,
 ) {
+    if (onBack != null) {
+        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
+            Icon(FlowGlyphs.ArrowBack, contentDescription = "Geri", tint = …onBackground)
+        }
+    }
     Text(title, …)
```

```diff
 fun EytbScreenScaffold(
     title: String, tab: EytbTab, onSelect: (EytbTab) -> Unit,
     actions: @Composable RowScope.() -> Unit = {},
+    onBack: (() -> Unit)? = null,
     content: @Composable () -> Unit,
 ) {
+    if (onBack != null) BackHandler(onBack = onBack)   // sistem geri tuşu/jesti aynı yoldan
     …
-    EytbTopBar(title = title, actions = actions)
+    EytbTopBar(title = title, actions = actions, onBack = onBack)
```

`BackHandler` olmadan kanal sayfasındayken geri basmak etkinliği kapatır (uygulamadan çıkar).

## 4. `app/src/main/kotlin/dev/eytb/EytbRoot.kt` — üç nokta

### 4a. Rota: `Screen.Channel`

```diff
 private sealed interface Screen {
     data object Child : Screen
     data class Player(val videoId: String, val title: String) : Screen
+    data class Channel(val channelId: String) : Screen
     data object Gate : Screen
     data object Parent : Screen
 }
```

`ChildFlow`'da iki dal:

```diff
-        Screen.Child -> ChildFeed(
-            container = container,
-            onOpen = { video -> setScreen(Screen.Player(video.videoId.value, video.title)) },
-            onParent = { setScreen(Screen.Gate) },
-        )
+        Screen.Child ->
+            ChildFeed(
+                container = container,
+                channel = null,
+                onOpen = { video -> setScreen(Screen.Player(video.videoId.value, video.title)) },
+                onOpenChannel = { video -> setScreen(Screen.Channel(video.channelId.value)) },
+                onParent = { setScreen(Screen.Gate) },
+            )
+
+        is Screen.Channel ->
+            ChildFeed(
+                container = container,
+                channel = ChannelId(current.channelId),
+                onOpen = { video -> setScreen(Screen.Player(video.videoId.value, video.title)) },
+                onOpenChannel = null,      // kanalın kendi sayfasında "Kanala git" çizilmez
+                onParent = { setScreen(Screen.Gate) },
+                onBack = { setScreen(Screen.Child) },
+            )
```

`Screen.Channel` **bizim**, kopya değil: allowlist'teki bir kanalın son videoları, feed'in
aynı kartıyla (`container.content.latestUploads` → kapı). Ticket 19 bunu Flow'un kopyalanan
kanal ekranıyla değiştirir. "Kanala git" bir yere gitmesin diye değil, bugün bir yere
gidebilsin diye var; yeni bir içerik yolu açmıyor.

### 4b. `ChildFeed` — uzun basma + kabuk

`ChildFeed`in imzası ve gövdesi worktree'de yazılı; ana checkout'ta yapılacak **en küçük**
değişiklik şu üç ekleme:

```diff
 private fun ChildFeed(
     container: AppContainer,
+    channel: ChannelId?,
     onOpen: (VideoSummary) -> Unit,
+    onOpenChannel: ((VideoSummary) -> Unit)?,
     onParent: () -> Unit,
+    onBack: (() -> Unit)? = null,
 ) {
     val revision = container.revision
-    val channels = remember(revision) { container.allowlist() }
+    val channels = remember(revision, channel) {
+        if (channel == null) container.allowlist() else listOf(channel)
+    }
+
+    // Hızlı eylemler: menü, indirme popup'ı ve geri bildirim kabuğu.
+    var quickActionsFor by remember { mutableStateOf<VideoSummary?>(null) }
+    var resumeVersion by remember { mutableIntStateOf(0) }
+    val snackbar = remember { SnackbarHostState() }
+    val quickActions = remember(container) { VideoQuickActionsState(container) }
+    val haptics = LocalHapticFeedback.current
```

…ve `LaunchedEffect(revision, refresh)` → `LaunchedEffect(revision, refresh, channel)`,
`channels.map { channel -> … }` içindeki gölgeleme `current` olarak yeniden adlandırılır
(worktree'de öyle).

Menü, kabuk ve kart:

```diff
     LaunchedEffect(revision, refresh, channel) { … }

+    quickActionsFor?.let { video ->
+        VideoQuickActionsBottomSheet(
+            video = video,
+            channelName = container.channelName(video.channelId),
+            state = quickActions,
+            onDismiss = { quickActionsFor = null; resumeVersion++ },
+            onOpenChannel = onOpenChannel?.let { open -> { quickActionsFor = null; open(video) } },
+        )
+    }
+    QuickActionsHost(
+        snackbarHostState = snackbar,
+        container = container,
+        state = quickActions,
+        channelName = { video -> container.channelName(video.channelId) },
+    )
+
     EytbScreenScaffold(
-        title = "eytb",
+        title = channel?.let { container.channelName(it) ?: "Kanal" } ?: "eytb",
         tab = EytbTab.Watch,
         onSelect = { if (it == EytbTab.Parent) onParent() },
+        onBack = onBack,
         actions = { … },
     ) {
-        Column(modifier = Modifier.fillMaxSize()) {
+        Box(modifier = Modifier.fillMaxSize()) {
+          Column(modifier = Modifier.fillMaxSize()) {
             …
-                        MediaVideoCard(
+                        MediaVideoCard(
                             video = video,
                             channelName = container.channelName(video.channelId),
-                            watchProgress = watchProgressOf(video),
+                            watchProgress = remember(resumeVersion, video.videoId) { watchProgressOf(video) },
                             onClick = { onOpen(video) },
+                            onLongClick = {
+                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
+                                quickActionsFor = video
+                            },
                             contentDescription = accessibilityLabel(video, container),
                             modifier = animateMediaListItem(),
                         )
           }
+          SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
         }
     }
 }
```

`resumeVersion` gerekli: `PlaybackRuntime.resume` bir `Snapshot` durumu değil, "geçmişten
kaldır" sonrası ilerleme çubuğu kendiliğinden silinmez.

### 4c. `MediaVideoCard` / `VideoCardStacked` — `onLongClick`

```diff
 fun MediaVideoCard(
     video: VideoSummary, channelName: String?, watchProgress: Float?,
     onClick: () -> Unit, modifier: Modifier = Modifier,
     contentDescription: String? = null, uploadedLabel: String? = null,
+    onLongClick: (() -> Unit)? = null,
 )
```

`VideoCardStacked` içinde `Modifier.clickable(...)` → `Modifier.combinedClickable(interactionSource,
indication = null, onLongClick = onLongClick, onClick = onClick)`; `pressScale` aynı
`interactionSource`'a bağlı kaldığı için basış animasyonu uzun basışta da çalışıyor.
Titreşim (`HapticFeedbackType.LongPress`) **çağıranda**: menü açan yer tek yer (Flow'da da
titreşim eylemde, kartta değil).

## 5. Neden `ContinueWatchingShelf.kt` / `HistoryTab.kt` yaması yok

Bu iki dosya **base commit'te yok** (`7abeb8f`): ticket 12 (kütüphane/geçmiş/devam) ve
ticket 20 (geçmiş sekmesi) henüz yazılmadı. Uydurma dosya yaması yazmak yerine iki satır
kural bırakılıyor — bu iki yüzey geldiğinde:

```kotlin
// 1) Kart/ satır uzun basması — ChildFeed'deki ile aynı üç satır:
val haptics = LocalHapticFeedback.current
MediaVideoCard(…, onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); quickActionsFor = video })

// 2) Menü + popup kabuğu — ekran başına BİR kez (QuickActionsHost'un KDoc'u):
quickActionsFor?.let { video -> VideoQuickActionsBottomSheet(video, name, quickActions, onDismiss = …, onOpenChannel = …) }
QuickActionsHost(snackbarHostState = snackbar, container = container, state = quickActions, channelName = { it -> … })
```

Geçmiş satırında bugün `removeFromHistory` yalnız **devam konumunu** siliyor
(`PlaybackRuntime.resume`); kalıcı geçmiş satırı ticket 20 ile gelince silinecek şey o satır
olur ve `QuickActionUndo.RestoreResumePosition` yeniden yazılmalı (tek yer:
`VideoQuickActionsState.removeFromHistory`).

## 6. Kapı (ADR-0001) — iki popup da neden kapıyı atlamıyor

| Yol | Nereden geçiyor |
|---|---|
| Menüdeki "Kanala git" | `container.content.latestUploads` → `GatedContentSource` |
| Menüdeki "İndir" → popup'ın planı | `AppContainer.downloadPlan` → `DownloadRuntime.plan` → `GatedContentSource.streams`; reddedilirse `ContentDenied` → popup **ret metni** gösterir |
| Popup'ın "İndir"i | `DownloadService` → `runOne` → **yeniden** `DownloadRuntime.plan` (kapıdan) → tek bayt iner mi inmez mi bellidir |
| Menüdeki "Kopyala" | yalnız pano; hiçbir şey açmaz |
| Menüdeki "Geçmişten kaldır" | yalnız `ResumeStore.clear` |

Çıkarılan eylemler tam da bu yüzden çıktı: "YouTube'da aç" harici istemcide oynatır (allowlist
orada yok), paylaş aynı kapıyı açar.

## 7. Bilinen açık uçlar (bu ticket'ın dışı)

- `POST_NOTIFICATIONS` (API 33+) istenmiyor: izin verilmezse indirme sürer, bildirim görünmez
  (`download/src/main/AndroidManifest.xml` notu). Popup açılırken istemek ticket 27'nin işi.
- İndirme **ilerlemesi** popup'ta yok (bildirimde var). İndirilenler sayfası ticket 27.
- Menüde "kuyruğa ekle" yok: ticket 21 (oynatma listeleri) gelmedi.
- `Screen.Channel` geçici; ticket 19 onu Flow'un kopyalanmış kanal ekranıyla değiştirecek.
- `:gate/VideoSummary.uploadedAt` alanı bu worktree'de eklendi (base commit'te `:data-extractor`
  derlenmiyordu; MAIN checkout'ta aynı alan zaten var — çakışma çıkarsa **onlarınki** kalır).

---

## Ek — ana checkout'a uygulanırken düzeltilen iki nokta

Bu dosya `7abeb8f` ağacına göre yazıldı; uygulandığı ağaçta iki şey farklıydı:

1. **§5 geçersiz:** `ContinueWatchingShelf.kt` ve `HistoryTab.kt` artık **var** (ticket 12/20).
   Şerit uzun basmayı **aldı** (`onLongClick` → `WatchRow.toSummary()` → aynı menü); Geçmiş
   satırı **almadı** — geçmiş silme yalnız ebeveynin işi (`AGENTS.md`), o yüzden menüde
   "geçmişten kaldır" satırı hiç yok.
2. **`Screen.Channel` eklenmedi:** kanal iç sayfası zaten var (`Screen.ChannelVideos`, ticket 19),
   ve `onBack`/`BackHandler` desteği `EytbChrome`'da hazır. Menüdeki "Kanala git" o durağa
   gidiyor (`container.content.channelUploads` → kapı), ikinci bir kanal rotası açılmadı.
