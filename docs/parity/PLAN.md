# Parite düzeltme planı — 8 denetim raporunun sentezi

Kaynak raporlar: `docs/parity/{player-core,player-ui,feed-cards,search,downloads,library,persistence,lifecycle}.md`
(anlık görüntü: `HEAD = 26d4e0d` + denetim sırasındaki commit edilmemiş çalışma ağacı).

Sıra: **kullanıcıyı fiilen etkileyen** → **veri kaybı riski** → **bakım/okunabilirlik**.
Aynı kök nedeni paylaşan bulgular tek maddede birleştirildi (birleştirme tablosu en sonda).
ADR kaynaklı meşru sapmalar plana alınmadı; en sonda ayrıca listelendi.

---

## Şimdi — ilk 5

### P1 · Altyazı seçimi çökmesi · KRİTİK · M
- **ne:** Altyazı oturumunu Compose'da saklanan `TrackGroup` nesnesinden kurtar: seçimi `PlaybackService` içinde canlı `Tracks`'ten **kimlikle** (`trackId|dil|auto|translated`) çöz, yalnız `setPreferredTextLanguage` + `setPreferredTextRoleFlags` yaz; oturum belleğinde dil değil kimlik sakla, `subtitlesResolvedFor` ile `resolvedKey`'i tek biçime indir.
- **dosyalar:** `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:134-162, 402-416, 434-472, 475-521` · `playback/src/main/kotlin/dev/eytb/playback/PlaybackService.kt` (`SessionCallback`) · `gate` `SubtitleTrack.id`
- **kopyala:** `references/libretube/.../services/AbstractPlayerService.kt:181-197` + `helpers/PlayerHelper.kt:574-588` · `references/flow/.../player/subtitle/SubtitleTracks.kt:79-86, 127-156` + `EnhancedPlayerManager.kt:1229-1233`
- **kanıt:** `player-core.md` #1 (kritik) + #7 (aynı kök: seçim nesnesi/dil, kimlik değil)

### P2 · Durdurma tek huni değil: çıkıştan/görev kaldırmadan sonra oynatma başlayabiliyor · KRİTİK · M
- **ne:** `prepareQueue`/`playQueueStep`'e hazırlama nesli koruması ekle (`prepareSingle`'daki kalıbın aynısı), `ACTION_STOP` `queue`'yu da boşaltsın; `onTaskRemoved`'ı `startService`+`runCatching`'e bırakmak yerine ACTION_STOP'un **aynı** temizlik gövdesine bağla.
- **dosyalar:** `playback/.../PlaybackService.kt:496-511, 575-598, 609-650, 723-734` · `app/.../AppContainer.kt:579-587` · `app/.../EytbApplication.kt:53-59`
- **kopyala:** nesil kalıbı kendi kodumuz `PlaybackService.kt:554-560`; görev kaldırma için `references/flow/.../service/VideoPlayerService.kt:121-147` + `TaskRemovalPolicy.kt:8-35`
- **kanıt:** `player-core.md` #2 (kritik) + `lifecycle.md` #1 (aynı kök: "durdur" tek ve korumasız bir yol)

### P3 · Devam konumu: yazma koruması + geri yükleme politikası · ORTA (veri kaybı) · M
- **ne:** `recordResume`'u `stop()/clearMediaItems()`den önce çağır ve `positionMs == 0 || STATE_IDLE → return` guard'ı ekle; `WatchStore.record` yeni süre ≤ 0 ise satırdaki süreyi korusun; `positionOf` Flow politikasından geçsin (≤500 ms → 0, kalan ≤1.5 sn veya ≥%98 → baştan).
- **dosyalar:** `playback/.../PlaybackService.kt:232-235, 499-511, 872-890, 912-933` · `playback/.../WatchStore.kt:97-100, 125-147` · `playback/.../WatchProgress.kt:43-52`
- **kopyala:** `references/flow/.../data/local/ViewHistory.kt:213-236` · `references/flow/.../player/PlaybackResumePolicy.kt:5-27` (saf fonksiyon, JVM testi) · `references/libretube/.../helpers/PlayerHelper.kt:834-837` + `AbstractPlayerService.kt:493-509` (sıra)
- **kanıt:** `lifecycle.md` #2 + `library.md` #3 + `player-core.md` #6 (üçü de aynı yazma/okuma sözleşmesi)

### P4 · İndirme kesinti kurtarma: retry yok, alan kontrolü geç, süreç ölümünde satır asılı · ORTA (veri/bant kaybı) · L
- **ne:** `NETWORK`/`HTTP_TRANSIENT` için 3 denemeli geri çekilmeli retry; toplam boyut ilk `Content-Range`'ta bilinince `hasRoomFor`/`maxBytes` **başlamadan** kontrol edilsin (`NO_SPACE` artık `.part` silmesin); açılışta non-terminal satırlar `QUEUED`'a çekilip süpürme (`.part` dahil) çalışsın.
- **dosyalar:** `download/.../RangeDownloader.kt:157-164, 265, 289-291, 323-328` · `download/.../DownloadPipeline.kt:188-244` · `download/.../LocalLibrary.kt:94-128` · `app/.../AppContainer.kt:321-326`
- **kopyala:** `references/newpipe/.../get/DownloadRunnable.java:118-150` (blok konumunu koruyan retry) · `.../download/DownloadDialog.java:845-852` (ön kontrol) · `.../service/DownloadManager.java:130-236` (açılışta toparlama)
- **kanıt:** `downloads.md` #1 + #2 + #3 (kök: kesinti terminal sayılıyor, kurtarma yolu yok)

### P5 · Oynatıcı bitiş ve seek: "tekrar oynat" ölü, bilinmeyen sürede başa sarma · ORTA · S
- **ne:** `hasEnded`'ı `player.playbackState == STATE_ENDED`'dan türet ve `onPlayPause`'a replay dalını ekle; `coerceIn(0L, durationMs)` yerine saf `seekTarget(requested, duration, isLive, lengthSeconds)` kullan (bilinmeyen süre = `Long.MAX_VALUE`, 0 değil).
- **dosyalar:** `app/.../EytbPlayerScreen.kt:377-382, 651-654, 849` · `playback/.../` (yeni saf fonksiyon + JVM testi)
- **kopyala:** `references/flow/.../ui/screens/player/stage/VideoStageControls.kt:158-169` · `references/flow/.../player/EnhancedPlayerManager.kt:1064` · `references/flow/.../player/PlayerSeekPolicy.kt:21-34`
- **kanıt:** `player-ui.md` #1 + `player-core.md` #5

---

## Sonra

Kullanıcıyı etkileyen kalanlar (sırayla):

6. **Arama durum makinesi** — `SearchState.Failed` + istisnayı yakala, yükleme dalı, sorgu değişince `scrollToItem(0)`, IME `onSearch` bağla, `page`'i `saveable`/tek anahtar yap. `app/.../SearchScreen.kt:91-117, 147-188` · `index-room/.../VideoSearch.kt:71-86`. Kopya: `SearchResultsBody.kt:160-190`, `SearchScreen.kt:104-115,139-144`. **M** (`search.md` #1-#4, #8)
7. **Arama kapsamı** — `video_fts`'e `channel_name_folded`, `LIMIT+1` ile görünür kesme, `sweepRevision`'ı etkinin anahtarına ekle. `index-room/.../{VideoEntity,IndexDao,Mapping,VideoSearch}.kt` · `app/.../SearchScreen.kt:102`. Kopya: `SubscriptionDAO.kt:27-33`. **M** (`search.md` #5-#7)
8. **Geri alma yolları** — playlist'ten çıkarma için snackbar+geri koyma çifti; geçmiş `restore` daha yeni satırı ezmesin. `app/.../PlaylistDetailRoute.kt:156-171` · `app/.../AppContainer.kt:970-990` · `playback/.../WatchStore.kt:210-213`. Kopya: `PlaylistDao.kt:140-157,183-189,195-201` · `WatchHistoryDao.kt:16-21`. **M** (`library.md` #4, #5, #8)
9. **Feed** — oyuncudan dönüşte yeniden çekme + kaydırma kaybı, ilk karede "video yok", ilerleme snapshot state, `now` tikini daralt, birleştirmede `distinctBy`. `app/.../EytbRoot.kt:284, 532-572, 674, 798-806` · `playback/.../WatchStore.kt:90-104`. Kopya: `HomeFeedBody.kt:88-96,108-121,204-219` · `VideoCardState.kt:76-110` · `HomeUiStateNormalization.kt:6-24`. **M** (`feed-cards.md` #1-#3, #5, #15)
10. **Oynatma hatası görünür olsun** — `onPlayerError`'da önce `recordResume()`, sonra `Unavailable/NetworkUnavailable` yayınla; hata kodu → eylem tablosu. `playback/.../PlaybackService.kt:827-834` · `app/.../EytbPlayerScreen.kt:941-999`. Kopya: `references/newpipe/.../player/Player.java:1555-1607`. **M** (`player-core.md` #4)
11. **Kanal sayfası** — birleştirmede `distinctBy { videoId }`; tazelemeyi 3'lü paralel yap. `app/.../ChannelsTab.kt:114-125, 337` · `ui/flow/.../channel/ChannelScreen.kt:207`. Kopya: `ContentDeduplication.kt:3-16` · `FeedTabPagingSource.kt:55,78` · `FeedLoadManager.kt:128-129`. **S** (`library.md` #6, #7)
12. **Parça/oynatma durumu** — `playWhenReady` istekte taşınsın (kalite değişimi duraklatılmış videoyu başlatmasın); ses parçası seçimi gerçekten bağlansın. `playback/.../PlaybackService.kt:386-392` · `app/.../EytbPlayerScreen.kt:894-908` · `app/.../settings/PlayerSettingsSheet.kt:50`. Kopya: `MediaLoader.kt:200-210` · `PlayerSettingsSheetHost.kt:99-113`. **S** (`player-core.md` #3, #8)

Veri/kalıcılık riski:

13. **Profil silme bütünlüğü** — `feedVisits.forget(id)` ekle, veriyi önce sil / ayarı **en son** sil (ADR-0006 "sessiz veri kaybı yok"). `app/.../AppContainer.kt:1109-1136` · `app/.../FeedVisitStore.kt:59-62`. Kopya fikri: NewPipe cascade `Migrations.kt:80`. **S** (`persistence.md` #1, #2)
14. **PIN fail-closed** — kayıt okunabiliyorken `setupDone == false` diye `NeedsSetup` dönmesin; `Ready(record)` dönsün (ADR-0004). `app/.../ParentStore.kt:173-186`. **S** (`persistence.md` #8)
15. **Ana thread disk I/O** — açılış disk işleri (prefs göçü, `journal.read()`, `denialLog.load()`) ve 10 sn'lik `record()` yazımı IO'ya; `rows()` keyset sayfalama. `app/.../EytbApplication.kt:38` · `AppContainer.kt:371,1074,1140` · `SqliteWatchJournal.kt:73-89` · `WatchStore.kt:76-91,146`. Kopya: `WatchHistoryDao.kt:44-65` · `WatchProgressStore.kt:40-108` · `HistoryRecordManager.kt:281-289`. **M** (`library.md` #1, #2 + `persistence.md` #6)
16. **Transaction'lar ve göç testleri** — `track()`/`save()` ve `SqliteBudgetJournal.read()` tek transaction; iki göç için satır doğrulayan test. `index-room/.../RoomVideoSearchIndex.kt:149,213,298-301` · `app/.../SqliteBudgetJournal.kt:104-146` · `app/src/test/**`. Kopya: `StreamStateDAO.kt:41-46` · `FeedDAO.kt:161-167` · `DatabaseMigrationTest.kt:38-118`. **M** (`persistence.md` #3, #4, #5)
17. **İndirme servisi maliyeti/kuyruğu** — `startForeground` yalnız durum geçişinde; ikinci istek `QUEUED` kaydı olsun ve bitince sıradaki başlasın; defter `fsync` + bozuk satır karantinası; iptal `disconnect()`; errno ile `ENOSPC/EACCES`; terminal yazımlar tek huni. `download/.../{DownloadService,DownloadRecord,HttpUrlRangeHttp,DownloadPipeline}.kt`. Kopya: `DownloadManagerService.java:337-343` · `DownloadService.kt (libretube):405-418,506-535` · `DownloadRunnable.java:171-183` · `DownloadMission.java:316-338`. **M** (`downloads.md` #4-#10)
18. **Erişilebilirlik/semantik** — kart künyesi tek kez okunsun (görsel `contentDescription = null`), transport düğmelerine `Role.Button`+etiket, altyazı toggle'ı `checkable` kabuk, çift dokunma bölgeleri (`TapZone`, 800 ms birikim). `VideoCardThumbnail.kt:98` · `ContinueWatchingShelf.kt:141-160` · `PlayerTransportControls.kt:117-131,207-262` · `VideoPlayerTopBar.kt:161-170` · `EytbPlayerScreen.kt:761-773`. Kopya: `MediaThumbnail.kt:75-88` · `PlayerTransportControls.kt:163-179` · `TopBarToggleIconButton.kt:42-108` · `DoubleTapSeekZones.kt:1-28`. **M** (`feed-cards.md` #4 + `player-ui.md` #7, #8, #9)
19. **Oyuncu jest/yaşam döngüsü küçükleri** — parlaklık tohumu `-1f` + çıkışta `BRIGHTNESS_OVERRIDE_NONE`, drag `finally`, sürükleme tabanı canlı `currentPosition`, `onDestroy`'da `stopForeground`, rota `Saver`'ı + `configChanges` genişletme. `PlayerDragGestures.kt:125-128,154-163,200-202,268-323` · `EytbPlayerScreen.kt:350` · `PlaybackService.kt:232-254` · `AndroidManifest.xml:32` · `EytbRoot.kt:186`. Kopya: `PlayerWindowEffects.kt:117-119` · `PlayerDragGestures.kt:388-390,583-597` · `PlayerService.java:220-236`. **S** (`player-ui.md` #2-#5 + `lifecycle.md` #4, #5)

Bakım/okunabilirlik (tek paket hâlinde, davranış değişikliği küçük):

20. **Kopya/K-Doc/ölçü düzeltmeleri** — `padMinutes` dolgusu, rozet `6.dp`, şeritte `12.dp` + `thumbnailGradientOverlay()`, yığın kart dikey dolgusu, `maxLines = 2`, `contentType`, `animateMediaListItem` sabitleri, `MediaSeekBar` KDoc/SliderState, `SwipeToDelete` KDoc'unun ters çevrilmiş cümlesi, `LEGACY_*` adları, sıralamada ikinci anahtar, `itemsIndexed`, `runCatching` yerine iptali yeniden atan `catch`, allowlist'i satır satır yazma, `"--:--"` yerine rozetsiz. `EytbFormat.kt` · `PlayerTimePill.kt` · `VideoCardThumbnail.kt` · `ContinueWatchingShelf.kt` · `VideoCardStacked.kt` · `EytbRoot.kt` · `FlowInteractionModifiers.kt` · `MediaSeekBar.kt` · `SwipeToDelete.kt` · `ParentStore.kt` · `WatchProgress.kt` · `PlaylistsTab.kt`. Kopya: `FormatUtils.kt:24-29` · `MediaThumbnail.kt:31` · `VideoCardStacked.kt:53,82,164` · `HomeFeedGrid.kt:91-96,180` · `MediaSeekBar.kt:117-134` · `DownloadSwipeToDelete.kt:40-42` · `Migrations.kt:43-62` · `HomeFeedLoader.kt:418-422` · `SubscriptionDAO.kt:92-99`. **S**

---

## Birleştirme tablosu (tekrarlar)

| Plan maddesi | Birleşen bulgular | Ortak kök neden |
|---|---|---|
| P1 | player-core #1, #7 | Altyazı seçimi UI'da nesne/dil olarak taşınıyor; karar oynatıcının içinde kimlikle verilmeli |
| P2 | player-core #2, lifecycle #1 | "Durdur" tek ve korumasız bir yol; her yeni hazırlama/durdurma noktası onu atlıyor |
| P3 | player-core #6, library #3, lifecycle #2 | Devam konumu yazma (0/IDLE koruması, süre koruması) ve okuma (tolerans) sözleşmesi tek yerde değil |
| P4 | downloads #1, #2, #3 | Kesinti terminal sayılıyor; başlamadan önce ve açılışta kurtarma adımı yok |
| P5 | player-ui #1, player-core #5 | Oynatıcının gerçek durumu yerine konum tahmini kullanılıyor |
| 8 | library #4, #5, #8 | Geri alma yolu mevcut/yeni durumu ve görünen/ham listeyi ayırmıyor |
| 9 | feed-cards #1, #2, #3, #5, #15 | Feed durumu kompozisyona bağlı; itme yerine çekme |
| 13 | persistence #1, #2 | Profil silme "elle çağrı listesi" + ters sıra |
| 15 | library #1, #2 + persistence #6 | Kullanıcı verisi yazan depolar için IO/tembel okuma ayrımı yok |
| 19 | player-ui #2-#5 + lifecycle #4, #5 | Kopyalanan jest/servis kodundan koruma blokları düşürülmüş |

## Plana alınmayan meşru sapmalar (ADR)

Bunlar bulgu değil; plana madde olarak girmemeli:

- Oynatıcının serviste olması ve UI'ın yalnız `MediaController` görmesi (ADR-0001) — P1'in **çözüm şekli** bu kısıta uyar.
- Oynatıcıdan çıkınca oynatmanın durması, arka plan/PiP'in olmaması (ürün kararı) — P2 yalnız *durdurmanın çalışmamasını* düzeltir, kararı değiştirmez.
- Kalite değişiminin yeniden hazırlama olması (ADR-0002 tek `Representation`), canlı yayın/yorum/SponsorBlock/storyboard'un çıkarılması, mini-player'ın olmaması (ADR-0005 dosya kopyalama tablosu).
- Arama yalnız yerel indekste, ağ araması/öneri/geçmiş yok (ADR-0003); `@Fts4` + katlanmış gölge sütun bizim tasarımımız.
- İndirmenin tek işçi + sıralı iki iz olması, ilerlemenin diske yazılmaması (konum = dosya boyutu), indirmenin allowlist'ten muaf olmaması (ADR-0001, ADR-0006).
- Profil başına veri + tek PIN (ADR-0006), geçmiş silmenin **yalnız ebeveynde** olması (AGENTS.md; çocuk sekmesinde tek satır silme yok — `HistoryDeletionGuardTest`), toplu silmenin onaylı olması.
- İndeks veritabanının destructive migration ile silinmesi (türetilebilir önbellek) ve `PRAGMA foreign_keys`'in yalnız gerektiği yerde açık olması.
