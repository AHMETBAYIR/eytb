# Parite denetimi — Geçmiş · Listeler · Kanallar

Kapsam: `app/.../HistoryTab.kt`, `app/.../PlaylistsTab.kt`, `app/.../PlaylistDetailRoute.kt`,
`app/.../ChannelsTab.kt`, `app/.../SqliteWatchJournal.kt`, `app/.../SqlitePlaylistStore.kt`,
`playback/.../WatchStore.kt`, `playback/.../WatchProgress.kt`, `playback/.../PlaybackService.kt`
Upstream: `references/flow`, `references/newpipe`, `references/libretube`
Odak: konum kaydı sıklığı, silme davranışı, sıralama, sanal liste anahtarları.

Salt-okunur denetim: hiçbir kaynak dosya değiştirilmedi, hiçbir şey derlenmedi.

---

### 1. Konum yazımı ana thread'de, autocommit + fsync ile · ORTA

- **biz:** `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt:86` `mainHandler = Handler(Looper.getMainLooper())`;
  `PlaybackService.kt:903-920` 10 sn'lik döngü bu handler'a post ediliyor;
  `PlaybackService.kt:872-890` `recordResume()` → `PlaybackRuntime.watch.record(...)` **çağıran thread'de**;
  `playback/.../WatchStore.kt:146` `runCatching { journal?.write(row) }` (dispatcher yok);
  `app/.../SqliteWatchJournal.kt:91-108` `writableDatabase.insertWithOnConflict(..., CONFLICT_REPLACE)` — tek satır, kendi transaction'ı, dolayısıyla her 10 saniyede bir fsync.
  Oyuncu `PlaybackService.kt:165` `ExoPlayer.Builder(this)` ile **ana thread'de** kuruluyor, yani `Player.Listener` geri çağrıları da ana looper'da; servis zaten bir IO executor tutuyor (`PlaybackService.kt:88-91`) ama journal yazımı oraya gitmiyor.
- **upstream:** `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/player/effects/WatchProgressSaveEffect.kt:156-167` — aynı 10 sn ritmi, ama yazma `viewModel.saveWatchProgress(...)` üzerinden Room'un suspend yoluna (IO) gidiyor;
  `references/newpipe/.../local/history/HistoryRecordManager.kt:281-289` `saveStreamState` açıkça `rxCompletable(Dispatchers.IO)` + `withWriteTransaction` kullanıyor.
- **fark:** Ritim aynı (10 sn), ama upstream yazmayı IO'ya taşıyor; bizde her 10 saniyede bir ana thread'de transaction commit + fsync var — 16 ms kare bütçesinin tamamını yiyebilecek bir iş.
- **öneri:** `recordResume`'un journal yazımını servisin mevcut `ioExecutor`'ına post et (sıralı tek worker → sıra korunur); kopyalanacak desen: `HistoryRecordManager.kt:281-289`.
  Not: projenin kendi kuralı da bu — `app/.../ChannelsTab.kt:111-112` "Anlık görüntü **IO thread'inde** yazılıyor: `commit()` fsync yapar, arayüz thread'inde çağırmak kare düşürür" ve `SessionSupervisor` (`app/.../SessionSupervisor.kt:90-94`) bütçe yazımını ayrı bir worker looper'da yapıyor. Geçmiş yazımı bu kuralın tek istisnası.

---

### 2. `rows()` tek cursorla **tüm** tabloyu okuyor; açılışta ana thread'de, bellekte süresiz · ORTA

- **biz:** `app/.../SqliteWatchJournal.kt:73-89` — `query(TABLE_WATCH, COLUMNS, null, null, null, null, "updated_at_ms DESC")`: ne `WHERE` ne `LIMIT`; bütün profillerin bütün satırları tek `Cursor`'a, sonra `ArrayList`'e.
  `playback/.../WatchStore.kt:76-91` `hydrate` bu listeyi olduğu gibi belleğe alır ve **hiç bırakmaz** (`byProfile` yalnız `hydrate` içinde temizlenir).
  Çağrı yerleri: `app/.../AppContainer.kt:371` (`init` bloğu → `EytbApplication.kt:38` → `Application.onCreate`, yani **ana thread**), `AppContainer.kt:1074` (profil geçişi), `AppContainer.kt:1140` (profil silme).
  Okuma hatası `WatchStore.kt:78-80` `runCatching` ile yutuluyor (fail-closed) → `CursorWindow` taşması kullanıcıya "geçmiş tamamen boş" olarak görünür.
- **upstream:** `references/flow/.../data/local/dao/WatchHistoryDao.kt:44-59` anahtar-değer (keyset) sayfalama:
  `AND (timestamp < :beforeTimestamp OR (timestamp = :beforeTimestamp AND videoId > :afterVideoId)) ... LIMIT :limit`, KDoc'u gerekçeyi yazıyor: *"a single cursor over a long history outgrows its CursorWindow and fails on the refill (#1054)"*.
  `references/flow/.../data/local/WatchProgressStore.kt:40-41, 58, 108` — okuma tembel ("nothing is read until a reader subscribes"), son okuyucu gidince `STOP_TIMEOUT_MS = 5_000` sonra satırlar bırakılıyor, her yazmada yalnız dokunulan satır tazeleniyor (`:34`).
  Ölçek iddiası upstream'de kayıtlı: `.../entity/WatchHistoryEntity.kt:10-15` "46 000 watched videos → ~370 000 entries ... SQLite handles millions of rows".
- **fark:** Aynı veri, ama upstream sayfalayarak okuyup belleği bırakıyor; biz tek cursorla hepsini okuyor, açılış karesinde ana thread'i bloke ediyor ve satırları süreç ömrü boyunca tutuyoruz.
- **öneri:** `rows()`'u keyset sayfalarına çevir (`updated_at_ms < ? OR (updated_at_ms = ? AND video_id > ?)`, `LIMIT 200`) ve `hydrate`'i ya arka plana al ya da ilk sayfayla sınırla; kopyalanacak sorgu: `WatchHistoryDao.kt:44-65`.

---

### 3. Süre 0 gelirse kayıtlı süre siliniyor → satır "Devam et"ten sessizce düşüyor · ORTA

- **biz:** `PlaybackService.kt:360-366` satır `durationMs = streams.durationSeconds * 1000L` (kaynak `data-extractor/.../NewPipeContentSource.kt:175` `info.duration`; canlı yayında `-1` → `WatchStore`'da `coerceAtLeast(0)` → **0`);
  `PlaybackService.kt:396` `currentDurationMs = resolution.durationMs`;
  `PlaybackService.kt:872-890` her turda bu süre yazılıyor;
  `WatchStore.kt:125-147` `record` gelen süreyi olduğu gibi geçirir (0'ı "bilinmiyor" saymaz), `watch` REPLACE.
  Sonuç: `WatchProgress.kt:47-52` `fraction` `null`, `ContinueWatchingRule.canContinue` `false` → satır `resume`'dan `past`'a düşer, ilerleme bandı kaybolur (`positionMs` durur: `clamped()` `WatchProgress.kt:43-45` süre 0 iken kırpmıyor, yani konum fiziksel olarak duruyor ama ölçülemiyor).
- **upstream:** `references/flow/.../data/local/ViewHistory.kt:224-236` — bir kez yazılan süre korunuyor:
  `val resolvedDuration = duration.takeIf { it > 0 } ?: dao.getDuration(videoId) ?: 0L` ve KDoc: *"Opening a video before its stream resolves passes no duration, and taking that 0 would erase the length a real playback save had recorded — leaving a row with a position but nothing to measure it against, which is exactly what drops it from the progress map."* Aynı bloğun başlık koruması da var: `title = title.ifBlank { existing?.title.orEmpty() }`.
- **fark:** Upstream "yeni değer 0/boşsa eskisini koru" diyor; biz REPLACE ile 0'ı yazıp satırı kendi ölçütümüzün dışına itiyoruz.
- **öneri:** `WatchStore.record`'a tek satırlık koruma: yeni `durationMs <= 0` ise (varsa) satırdaki `durationMs`'i koru — kopyalanacak aralık `ViewHistory.kt:213-236`.

---

### 4. "Geri al", arada yazılmış daha yeni konumu koşulsuz eziyor · KUCUK

- **biz:** `app/.../HistoryTab.kt:114-122` sil → snackbar → `container.restoreHistory(removed)`;
  `app/.../AppContainer.kt:826-829` → `playback/.../WatchStore.kt:210-213` `restore` **hiçbir koşul olmadan** `byProfile[...] = row` + `journal?.write(row)` (REPLACE).
- **upstream:** `references/flow/.../HistoryViewModel.kt:341-343` `restoreHistoryEntry` → `ViewHistory.kt:253-257` `bulkSaveHistoryEntries` → `WatchHistoryDao.kt:16-21` `@Insert(onConflict = OnConflictStrategy.IGNORE)` + KDoc `:17-19`: *"Uses IGNORE so that actual watch-progress records already in the DB are never overwritten"*.
  (Flow'un `restoreEntry`/`upsertAll` varyantı da var — `ViewHistory.kt:260-263` — ve o yalnız *başka* bir geri alma yolunda kullanılıyor: `data/engagement/VideoFeedbackUseCase.kt:141`.)
- **fark:** Aynı geri alma davranışı, ama upstream çakışmada **yeni satırı** bırakıyor; biz eski satırı yazıp çocuğun o arada ürettiği ilerlemeyi siliyoruz.
- **öneri:** `restore`'u "satır yoksa **veya** `mevcut.updatedAtMs <= row.updatedAtMs` ise yaz" koşuluna bağla (tek yerde, `WatchStore.restore`).

---

### 5. Listeden video çıkarma geri alınamıyor — Geçmiş'te aynı eylem geri alınabiliyor · ORTA

- **biz:** `app/.../PlaylistDetailRoute.kt:165` `onRemove = { container.removeFromPlaylist(playlistId, item.videoId) }` — snackbar yok, geri alma yok;
  `app/.../AppContainer.kt:970-979` satırı siler, `closeGap` ile pozisyonları yeniden yazar; ekran yeniden çizilir, öğe gider.
  Aynı uygulamada Geçmiş tarafı `HistoryTab.kt:114-122` + `:204-222` ile geri alınabilir silme sunuyor.
- **upstream:** `references/flow/.../data/local/dao/PlaylistDao.kt:140-157` `takePlaylistVideos` — *"Removes [videoIds] as one change and returns their entries, so the removal can be undone"*; `PlaylistDao.kt:183-189` `restorePlaylistVideos` — *"Puts entries back where they were, with their original position and date added"*;
  `references/flow/.../ui/components/library/PlaylistVideoSwipe.kt:50-52` — *"a removed video leaves with the swipe, and the host's Undo brings it back"*.
- **fark:** Upstream liste öğesi silmeyi de geri alınabilir yazmış (take/restore çifti), biz yalnız geçmiş satırında yapmışız; çocuğun listeden yanlışlıkla çıkardığı video geri gelmiyor.
- **öneri:** `PlaylistDetailRoute`'da `HistoryTab.kt:114-122` desenini kullan (snackbar + geri yaz); geri yazma için `SqlitePlaylistStore`'a al-tip-geri-koy çifti ekle — kopyalanacak aralık `PlaylistDao.kt:140-157` + `:183-189`.

---

### 6. Kanal sayfası sayfalaması aynı videoyu iki kez ekleyebiliyor (anahtar çakışması) · ORTA

- **biz:** `app/.../ChannelsTab.kt:337` `videos = loaded.videos + page.items` — hiçbir tekilleştirme yok;
  `app/.../ui/flow/ui/screens/channel/ChannelScreen.kt:207` `items(state.videos, key = { it.videoId.value })`.
  Devam (continuation) imleci yeni bir video eklendiğinde pencere kayar ve önceki sayfanın son öğesi tekrar gelebilir; o zaman aynı `videoId` iki kez hem **satır olarak** hem **anahtar olarak** listede olur.
- **upstream:** `references/flow/.../data/paging/FeedTabPagingSource.kt:55` `private val seen = DistinctKeyTracker()` ve `:78` `results += seen.filter(page.items...) { it.pagingKey() }` — sayfa birleştirmede anahtar filtresi;
  `references/flow/.../data/model/ContentDeduplication.kt:3-16` `distinctByNonBlankKey` / `mergeDistinctByNonBlankKey`;
  aynı tekilleştirme yardımcısı başka iki çağrı yerinde de kullanılıyor: `ui/components/home/ContinueWatchingShelf.kt:70-73` `entries.distinctByNonBlankKey(...)` ve `data/comments/CommentsPager.kt:183`.
- **fark:** Upstream "anahtarlı listeye verilen her kaynak, anahtar tekilleştirmesinden geçer" kuralını üç yerde uygulamış; bizim kanal sayfası ham birleştirme yapıyor → aynı video iki kez görünür ve `animateItem`/kaydırma bağlamı yanlış satıra bağlanır.
- **öneri:** `(loaded.videos + page.items).distinctBy { it.videoId.value }`; kopyalanacak aralık `ContentDeduplication.kt:3-16` (+ `FeedTabPagingSource.kt:55,78` kullanım deseni).

---

### 7. Kanal listesi tazeleme sıralı: N kanal = N × RTT · ORTA

- **biz:** `app/.../ChannelsTab.kt:114-125` — `withContext(Dispatchers.IO) { channels.map { id -> runCatching { container.content.latestUploads(id, max = 1) } } }`: tek `map`, yani tek tek, sırayla; `latestUploads` ağa çıkıyor (`HttpFetcher` varsayılanı `app/.../HttpsFetcher.kt:29-30` → connect 20 sn, read 30 sn).
  Aynı desen feed'de de var: `app/.../EytbRoot.kt:566-570`.
- **upstream:** `references/newpipe/.../local/feed/service/FeedLoadManager.kt:128-129` `.parallel(PARALLEL_EXTRACTIONS, PARALLEL_EXTRACTIONS * 2).runOn(Schedulers.io(), PARALLEL_EXTRACTIONS * 2)`; `:356` `private const val PARALLEL_EXTRACTIONS = 3` — abonelik tazeleme 3'lü paralel.
- **fark:** Upstream 3 kanalı aynı anda çekiyor; bizde N kanal tek sıraya giriyor, tek yavaş kanal listenin tamamını geciktiriyor (10 kanal × tek kanal gecikmesi; her biri ayrıca 20/30 sn zaman aşımına kadar bekleyebilir).
- **öneri:** `coroutineScope { channels.map { async { ... } }.awaitAll() }` + 3'lük eşzamanlılık sınırı; kopyalanacak fikir `FeedLoadManager.kt:128-129`.

---

### 8. Liste öğesi taşıma: düğme **görünen** indekse göre açık, taşıma **ham** listede yapılıyor · ORTA

- **biz:** `app/.../PlaylistDetailRoute.kt:156-171` — `index = items.visible.indexOf(item)` (allowlist süzgecinden geçmiş liste) ile oklar açılıyor;
  `app/.../AppContainer.kt:982-990` `movePlaylistItem` ise `PlaylistRules.move(before, videoId, delta)` çağırırken `before = playlistJournal.items(...)` = **ham** liste (gizlenmiş öğeler dahil).
  Gizlenmiş bir öğe görünen iki öğenin arasındaysa (ör. ham = `[A, B(gizli), C]`, görünen = `[A, C]`), A'daki "Aşağı taşı" ham listede A↔B takasını yapar: görünen sıra değişmez, yani **açık düğme hiçbir şey yapmaz**.
- **upstream:** `references/flow/.../ui/screens/playlists/PlaylistDetailList.kt:121-147` — `itemsIndexed(items = videos, key = { _, video -> video.id })` ve `onMoveUp = { onMoveVideo(video, index - 1) }`: hedef **render edilen listenin** mutlak indeksi;
  `references/flow/.../data/local/dao/PlaylistDao.kt:195-201` `reorderPlaylistVideos(orderedVideoIds)` — *"Applies a whole new order at once"*, yani yazma da render edilen sıraya göre.
- **fark:** Upstream kararı ve uygulamayı aynı liste üzerinde veriyor; biz kararı görünen, uygulamayı ham liste üzerinde veriyoruz — araya giren gizli öğe taşımayı yutuyor.
- **öneri:** `movePlaylistItem`'a görünen sırayı (ya da mutlak hedef indeksi) geçir; `PlaylistRules.move`'u render edilen listeye uygula — kopyalanacak imza `PlaylistDetailList.kt:144-147` + `PlaylistDao.kt:195-201`.

---

### 9. Sıralamada eşitlik anahtarı yok (HashMap sırasına düşüyor) · KUCUK

- **biz:** `playback/.../WatchProgress.kt:158-170` `historySections` → `sortedByDescending { it.updatedAtMs }`, ikinci anahtar yok; girdi `WatchStore.rows(profile)` = `byProfile[profile]?.values?.toList()` (`WatchStore.kt:111-113`) yani **HashMap** sırası.
  Aynı `updatedAtMs` (tek milisaniyede `record` + `markFinished`, ya da iki hızlı silme-geri alma) → sıra HashMap sırasına, yani yeniden hidrasyon sonrası değişebilir.
- **upstream:** `references/flow/.../data/local/dao/WatchHistoryDao.kt:54-55` `ORDER BY timestamp DESC, videoId ASC` — eşitlikte kimlik ikinci anahtar;
  bizim kendi kodumuz da bu kuralı biliyor: `lists/.../PlaylistRules.kt:104-105` `compareBy({ it.position }, { it.videoId.value })` ve `SqlitePlaylistStore.kt:112` `ORDER BY position ASC`.
- **fark:** Upstream (ve bizim liste modülümüz) beraberlikte kararlı bir ikinci anahtar veriyor; geçmiş bölümlemesi vermiyor.
- **öneri:** `compareByDescending<WatchRow> { it.updatedAtMs }.thenBy { it.video.value }` (hem `historySections` `WatchProgress.kt:166` hem `continueWatching` `WatchProgress.kt:118`).

---

### 10. `rows.indexOf(row)` — O(n²) ve tam eşitliğe bağlı indeks · KUCUK

- **biz:** `app/.../PlaylistsTab.kt:119-120` `items(rows, key = { it.playlist.id.value }) { row -> val index = rows.indexOf(row) }` — her satırın kompozisyonunda tüm liste taranıyor ve `PlaylistRowData`'nın tam eşitliği kullanılıyor (kapak/sayaç değişince satır nesnesi değişir).
- **upstream:** `references/flow/.../ui/screens/playlists/PlaylistDetailList.kt:121-147` `itemsIndexed(...) { index, video -> ... }` — indeks sağlayıcıdan geliyor, arama yok.
- **fark:** Aynı iş, ama upstream indeksi `itemsIndexed`'dan bedava alıyor; biz her satır için doğrusal arama yapıyoruz (n küçük olduğu için bugün ölçülmez, n büyüyünce kare başına n²).
- **öneri:** `itemsIndexed(rows, key = { _, row -> row.playlist.id.value })` — kopyalanacak imza `PlaylistDetailList.kt:121-122`.

---

### 11. `SwipeToDelete` KDoc'u kodun **tersini** söylüyor (bir sonraki düzeltmeyi tuzağa çekiyor) · KUCUK

- **biz:** `app/.../ui/flow/ui/components/library/SwipeToDelete.kt:55-57` — *"`remember` değil `rememberSaveable`: liste anahtarla geri yükleniyor; 'geri al' ile geri gelen satır kaydırılmış hâlde dönüp kendini yeniden silmemeli"*; kod ise `:66` `remember { SwipeToDismissBoxState(...) }` — yani **tam tersi**, ve doğru olan bu.
- **upstream:** `references/flow/.../ui/components/library/DownloadSwipeToDelete.kt:40-42` — *"Not rememberSaveable: the grid restores saved state by key, so a download brought back by Undo would return already swiped away and delete itself again."* (aynı cümle `PlaylistVideoSwipe.kt:70-71`).
- **fark:** Upstream'in cümlesi "rememberSaveable **kullanma**" diyor; bizim KDoc'a çevrilirken "`remember` değil `rememberSaveable`" olmuş, yani anlam tersine dönmüş; kodu o cümleye göre "düzelten" biri `rememberSaveable`'a geçerse geri alınan satır kaydırılmış hâlde dönüp kendini yeniden siler.
- **öneri:** KDoc'u upstream'in cümlesiyle değiştir (kopyalanacak metin `DownloadSwipeToDelete.kt:40-42`); kod dokunulmasın.

---

## Meşru sapmalar (bulgu değil)

- **Shorts yolları yok** (Flow'un `HistoryFilterRow`, `HistorySort`, `clearShortsHistory`, `onShortsQueue`): `app/.../HistoryTab.kt:50-72` özellik çıkarımı notu; shorts akışı kapsam dışı, `WatchRow`'da `isShort` taşınmıyor (`playback/.../WatchProgress.kt:25-28`).
- **`enrichFromApi` yok** (Flow `HistoryViewModel.kt:270-320` geçmişteki eksik künyeyi YouTube'dan çekiyor): ADR-0001 gereği allowlist dışı kanalın kimliğiyle dış dünyaya veri yolu açardı; satır yalnız izlenme anındaki veriden çiziliyor.
- **Sıralama seçeneği yok** (Flow `HistorySort.Newest/Oldest`, `HistoryViewModel.kt:62-65`, seçim `:92-93` ve `:197`): tek sıra bilinçli (`HistoryTab.kt:54-55`).
- **"Geçmişi temizle" konumları da siler, onay kutusu yok** (LibreTube `ui/fragments/WatchHistoryFragment.kt:118-140` "also clear watch positions" seçeneği sunuyor): bizde tek davranış ve diyalog metni bunu açıkça yazıyor (`HistoryTab.kt:204-222`); ayrıca bütçeye dokunmuyor (ayrı dosya: `SqliteWatchJournal.kt:20-31` ve `:136-138`).
- **Kanal allowlist'ten çıkınca satır silinmiyor, gizleniyor** (Flow/LibreTube'da allowlist karşılığı yok): `AppContainer.kt:782-792` + `playback/.../WatchProgress.kt:104-107`; `lists/.../PlaylistVisibility.kt:51-56` aynı kuralı listeler için veriyor.
- **Tek satır silme geri alınabilir, toplu silme değil** (Flow'da da tek satır geri alınabilir: `HistoryScreen.kt:78-89`); bizim ek olarak uzun basma ve TalkBack `customActions` yolu var (`HistoryTab.kt:233-262`).
- **`Playlist` modelinde `remoteId`/`isMusic`/`provider` yok** (`lists/.../Playlist.kt:14-23`): tek tür, hesap yok, senkron yok.

## Kopyalanabilir bloklar (özet)

| Ne | Kaynak aralığı |
|---|---|
| Geçmiş sayfalama + gerekçe (CursorWindow #1054) | `references/flow/.../data/local/dao/WatchHistoryDao.kt:44-65` |
| "Yeni değer 0/boşsa eskisini koru" (süre + başlık) | `references/flow/.../data/local/ViewHistory.kt:213-236` |
| Sayfa birleştirmede anahtar tekilleştirme | `references/flow/.../data/model/ContentDeduplication.kt:3-16`; kullanım `data/paging/FeedTabPagingSource.kt:55,78` |
| Liste öğesi sil → geri al (take/restore çifti) | `references/flow/.../data/local/dao/PlaylistDao.kt:140-157, 183-189` |
| Taşımayı render edilen listenin indeksiyle yapmak | `references/flow/.../ui/screens/playlists/PlaylistDetailList.kt:121-147` |
| Paralel abonelik tazeleme | `references/newpipe/.../local/feed/service/FeedLoadManager.kt:128-129, 356` |
| Swipe state KDoc'u (rememberSaveable **değil**) | `references/flow/.../ui/components/library/DownloadSwipeToDelete.kt:40-42` |
