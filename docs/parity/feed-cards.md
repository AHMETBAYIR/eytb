# Parite denetimi · Feed ve kartlar

Salt-okunur denetim (kod yazılmadı, derleme/emülatör/cihaz yok; bütün iddialar statik okuma).

Bizim taraf:

- `app/src/main/kotlin/dev/eytb/EytbRoot.kt` — `ChildFeed` (481-827), `FeedVideoCard` (864-894),
  `AddToPlaylistButton` (834-849), `FreshnessStrip` (934-972), `watchProgressOf` (1002-1038),
  `accessibilityLabel` (1041-1048)
- `app/src/main/kotlin/dev/eytb/ContinueWatchingShelf.kt` (tamamı)
- `app/src/main/kotlin/dev/eytb/ui/flow/ui/components/shared/card/{MediaVideoCard,VideoCardStacked,VideoCardThumbnail}.kt`
- `app/src/main/kotlin/dev/eytb/ui/flow/ui/components/shared/{RemoteImage,MediaBadges,WatchProgressIndicators,FlowNewItemsButton,FlowInteractionModifiers}.kt`
- `gate/src/main/kotlin/dev/eytb/gate/FeedSections.kt`, `playback/.../WatchProgress.kt`

Upstream anlık görüntüsü (bu repodaki `references/` kopyaları):

- **Flow** — `ui/screens/home/{HomeScreen,HomeFeedBody,HomeFeedGrid,HomeFeedRow,HomeUiStateNormalization,HomeViewModel}.kt`,
  `ui/components/home/ContinueWatchingShelf.kt`,
  `ui/components/shared/{MediaThumbnail,WatchProgressIndicators,FeedGridSkeleton,FeedGridPlan,SkeletonPulse,FlowNewItemsButton}.kt`,
  `ui/components/shared/card/{MediaVideoCard,VideoCardStacked,VideoCardThumbnail,VideoCardSkeleton,VideoCardState,VideoCardDetails}.kt`.
  Karşılaştırılabilir tam ekran budur; bizim feed'imiz zaten Flow bileşenlerinden kopyalanmış.
- **LibreTube** — kart tarafında Compose değil View/RecyclerView var: `ui/adapters/VideoCardsAdapter.kt`
  (satır tipi ayrımı + rozet/ilerleme bağlama), `ui/extensions/{SetFormattedDuration,SetWatchProgressLength}.kt`.
  Yalnız **süre rozeti** ve **satır tipi** ekseninde kullanıldı.
- **NewPipe** — feed/kart tarafında Compose karşılığı yok; `StreamInfoItem.duration` sözleşmesi
  (bilinmeyen süre `-1`) için `data-extractor` üzerinden dolaylı dayanak.

---

## Bulgular

### Yüklenmemiş feed ilk karede "video yok" cümlesini kuruyor · ORTA
- biz: `app/src/main/kotlin/dev/eytb/EytbRoot.kt:674-687` — `videos.isNullOrEmpty() -> EmptyState("Gösterilecek video yok", "Kanalların son video listesi boş döndü.", "Ebeveyn modu")`. `videos` `null` başlıyor (`:498`), `loading` `false` başlıyor (`:501`); yüklemeyi başlatan `LaunchedEffect` (`:555`) **kompozisyondan sonra** koşuyor. Yani ilk karede `:661` (`loading && videos.isNullOrEmpty()`) ve `:666` (`channels.isEmpty()`) dalları atlanıp `:674` dalı seçiliyor ve çocuk, henüz hiçbir şey denenmemişken "liste boş döndü" okuyor.
- upstream: `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/home/HomeFeedBody.kt:204-217` — önce `uiState.isLoading && uiState.videos.isEmpty() -> FeedGridSkeleton(...)`; "boş" iddiası ise `:214-219`'da yalnız `uiState.error != null || !online` ile birlikte kuruluyor, yani **gerekçe varsa**.
- fark: "henüz yüklenmedi" ile "boş" ayrı durumlar değil; bizde `null` boş sayılıyor.
- öneri: `videos == null` için ayrı bir dal (skeleton/spinner) aç, boş cümleyi yalnız `videos != null && videos.isEmpty()` için kur — sıralama `HomeFeedBody.kt:204-219` ile aynı.

### Oyuncudan dönüş feed'i baştan çekiyor ve kaydırma konumunu atıyor · ORTA
- biz: `app/src/main/kotlin/dev/eytb/EytbRoot.kt:284` — `when (val current = screen)`; `Screen.Player` dalı (`:355`) `ChildFeed`'i kompozisyondan **çıkarıyor**. Onunla birlikte `rememberLazyListState()`/`rememberLazyGridState()` (`:540-541`) ve `LaunchedEffect(channels, refresh)` (`:555`) de gidiyor; geri dönüşte liste 0'a kayıyor ve **her kanal yeniden** `content.latestUploads` ile çekiliyor (`:566-572`). `screen` düz `remember` (`:186`), `SaveableStateHolder`/NavHost yok.
- upstream: `references/flow/.../ui/screens/home/HomeScreen.kt:83` — `viewModel: HomeViewModel = hiltViewModel()` (veri kompozisyon dışında), `:96` `rememberHomeGridStates()` (kaydırma durumu ekranın üstünde); `HomeFeedBody.kt:91-96` — `LifecycleStartEffect { viewModel.onHomeVisible() }`, yani dönüş yalnız sayfalamayı uyandırıyor (`HomeViewModel.kt:332-334` `onHomeVisible() { loadMore.onVisible() }`), feed'i yeniden çekmiyor.
- fark: bizde feed durumu kompozisyona bağlı, onlarda ViewModel + kalıcı grid state'e bağlı; bir video açıp dönmek N kanalın ağ turu demek.
- öneri: `videos/loading/lastVisit` ve `LazyListState`'i `ChildFlow` düzeyine (ya da bir `SaveableStateHolder`/ViewModel'e) taşı, tazelemeyi `LaunchedEffect` yerine görünürlük olayına bağla — `HomeFeedBody.kt:88-96` + `HomeViewModel.kt:332-334`.

### İlerleme çubuğu snapshot state'e bağlı değil (yalnız 30 sn'lik tikte tazeleniyor) · ORTA
- biz: `app/src/main/kotlin/dev/eytb/EytbRoot.kt:1031-1038` — `watchProgressOf` doğrudan `PlaybackRuntime.watch.positionOf(videoId)` okuyor (`:1034`); bu `synchronized` bir `HashMap` okuması (`playback/src/main/kotlin/dev/eytb/playback/WatchStore.kt:90`, `:97-104`), Compose state'i değil. Kart bu değeri `:884`'te alıyor, dolayısıyla ilerleme yazıldığında **hiçbir kart geçersizleşmiyor**; bant ancak başka bir sebeple (feed'de `now` tiki, `:532-538`) yeniden çizilince güncelleniyor.
- upstream: `references/flow/.../ui/components/shared/card/VideoCardState.kt:76-97` — ilerleme `State<CardProgressRows>`'a sarılı tek bir store'dan geliyor (`LocalVideoWatchProgress`), `:106-110` `rememberWatchProgress` ise `derivedStateOf { store.progressFor(videoId) }` ile **video başına** türetiyor: bir kayıt yazılınca yalnız o kart yeniden çiziliyor.
- fark: onlarda itme (state), bizde çekme (poll) — bizde bant yazılan konumu görmüyor.
- öneri: `WatchStore`'u snapshot state (ör. `SnapshotStateMap`) üzerinden yayınla ve okumayı `derivedStateOf` ile kart başına türet — desen: `VideoCardState.kt:76-110`.

### Kart etiketi iki kez okunuyor (metinler + görselin contentDescription'ı) · ORTA
- biz: `EytbRoot.kt:886` `contentDescription = accessibilityLabel(video, container)` → `MediaVideoCard.kt:90` → `VideoCardStacked.kt:88` → `VideoCardThumbnail.kt:98` → `RemoteImage.kt:67-70` `Image(contentDescription = ...)`. Sarmalayıcı `combinedClickable` (`VideoCardStacked.kt:76-81`) `mergeDescendants = true` uyguladığı için aynı düğümde hem başlık/künye **metinleri** hem de görselin **tam etiketi** birleşiyor: TalkBack "Me at the zoo, Kanal, 19 saniye" + "Me at the zoo" + "Kanal · 2 gün önce" + "19:32" okuyor. Aynı desen şeritte: `ContinueWatchingShelf.kt:149-160` (etiket) + `:141-146` (`combinedClickable`).
- upstream: `references/flow/.../ui/components/shared/MediaThumbnail.kt:75-88` — görsel `contentDescription = null` ile **dekoratif**; künye kartın kendi metinlerinden okunuyor ve kart `onLongClickLabel` veriyor (`VideoCardDetails.kt:130-137`).
- fark: bizim `VideoCardThumbnail.kt:54` KDoc'u "The image is decorative" diyor ama kod tam etiketi görsele veriyor — dokümanla kod çelişiyor.
- öneri: künyeyi kartın kendisine `Modifier.semantics { contentDescription = … }` ile bağla, görsele `null` geç — kaynak: `MediaThumbnail.kt:75-88`.

### "Yeni videolar" düğmesi kaydırma durumunu kompozisyonda okuyor · ORTA
- biz: `EytbRoot.kt:798-806` — `val firstVisible = if (grid) gridState.firstVisibleItemIndex else listState.firstVisibleItemIndex` inline `Box` gövdesinde; her öğe sınırında `ChildFeed`'in tamamı yeniden çiziliyor (`feedLayout`, `allowlist`, `uploadedAtText`, tüm kart lambdaları). `animateScrollToItem(0)` (`:801-804`) sırasında bu, kaydırılan her öğe için bir kez.
- upstream: `references/flow/.../ui/screens/home/HomeFeedBody.kt:108-121` — kaydırma durumu yalnız `snapshotFlow { gridState.layoutInfo… }` içinde, bir `LaunchedEffect`'te okunuyor; düğmenin görünürlüğü `:265` `uiState.pendingFeed != null && newVideosButtonEnabled` (ViewModel durumu), kaydırma konumundan değil.
- fark: okuma kompozisyonda (her öğe geçişinde tam feed), onlarda efekt içinde (kare başına yalnız akış).
- öneri: `val atTop by remember { derivedStateOf { … firstVisibleItemIndex == 0 } }` + okumayı küçük bir alt composable'a taşı — kaynak: `HomeFeedBody.kt:108-121`.

### Feed öğelerinde `contentType` yok · KUCUK
- biz: `EytbRoot.kt:712/729` (`gridItems`), `:763/778` (`items`) — `contentType` verilmemiş; bölüm başlıkları, "Tekrar izle" şeridi ve video kartı **aynı** yeniden kullanım havuzunda.
- upstream: `references/flow/.../ui/screens/home/HomeFeedGrid.kt:91-96` her satır için `contentType` veriyor ve `:180` `private enum class HomeContentType` ile havuzları ayırıyor (gerekçe yorumu: "A row-layout card and a stacked one have different trees, so each gets its own reuse pool"); LibreTube aynı işi `VideoCardsAdapter.kt:43-48` `getItemViewType` ile yapıyor.
- fark: farklı ağaçlar aynı havuzda → geri dönüşümde tam yeniden kompozisyon.
- öneri: üç tip (`card`/`header`/`shelf`) için `contentType = { … }` ekle — `HomeFeedGrid.kt:91-96`, `:180`.

### Süre bilinmiyorken rozet "--:--" yazıyor · KUCUK
- biz: `VideoCardThumbnail.kt:103-106` koşulsuz `MediaTextBadge(text = formatDuration(durationSeconds))`; `EytbFormat.kt:16` `seconds <= 0 → "--:--"`. Kaynak bilinmeyen sürede `-1` veriyor (`data-extractor/src/main/kotlin/dev/eytb/data/NewPipeContentSource.kt:266` → `StreamInfoItem.duration`). Şeritte aynı sonuç: `ContinueWatchingShelf.kt:134` ile hesaplanan `remainingSeconds` `:148`'de `durationSeconds` olarak geçiyor; konum süreye yaklaşınca 0 olup "--:--" basılıyor.
- upstream: `references/flow/.../ui/components/shared/MediaThumbnail.kt:88-97` — `if (durationSeconds != null && durationSeconds > 0)` rozeti; `references/libretube/.../ui/extensions/SetFormattedDuration.kt:8-13` — `duration < 0 → "CANLI"`, yani bilinmeyen süre bir **etiket** alıyor, sayı uydurulmuyor.
- fark: bilinmeyen süre bizde "--:--" diye bir metne dönüşüyor, onlarda rozet hiç çizilmiyor (Flow) / "canlı" yazıyor (LibreTube).
- öneri: rozeti `durationSeconds > 0` koşuluna bağla — kaynak: `MediaThumbnail.kt:88-97`.

### Ağ hatasında tek eylem "Ebeveyn modu" — yeniden deneme düğmesi yok · KUCUK
- biz: `EytbRoot.kt:674-687` — `error` metni gövdeye yazılıyor ama düğme her durumda "Ebeveyn modu" (`onAction = { onSelectTab(EytbTab.Parent) }`); yenileme yalnız üstteki `FreshnessStrip` "Yenile" düğmesinde (`:968-970`) var. Üstelik gövdeye **ham istisna metni** giriyor (`:582` `"${it.javaClass.simpleName}: ${it.message}"`).
- upstream: `references/flow/.../ui/screens/home/HomeFeedBody.kt:214-228` — `HomeErrorState(error = …, onRetry = viewModel::retry, …)` ve `HomeOfflineState.kt:39-54` (`FlowErrorState(onRetry = …)`), ayrıca bağlantı dönünce `BackOnlineEffect` + "tekrar çevrimiçi" düğmesi (`HomeFeedBody.kt:255-292`, `NetworkOnline.kt:27-33`).
- fark: bizde geçici ağ hatasının çözümü çocuğu ebeveyne göndermek; onlarda aynı ekranda "yeniden dene".
- öneri: hata dalına `onRefresh` (ve varsa yeniden-çevrimiçi tiki) bağla, ham istisna yerine sınıflandırılmış metin yaz — `HomeOfflineState.kt:39-54`.

### Yığın kartın dikey ölçüsü Flow'unkinden sapıyor (8 dp vs 0/12 dp) · KUCUK
- biz: `VideoCardStacked.kt:82` — `.padding(horizontal = inset, vertical = VideoCardDefaults.RowVerticalPadding /*8 dp*/)`, ardından iç kolon `:94-101` `padding(top = Inset /*12 dp*/)`, altta ek dolgu yok → thumbnail üstü **8 dp**, künye altı **8 dp**.
- upstream: `references/flow/.../ui/components/shared/card/VideoCardStacked.kt:53` — yığın kartta yalnız `horizontal` dolgu; `:82` `padding(start = …, top = 12.dp, bottom = 12.dp)` → thumbnail üstü **0**, künye altı **12 dp**. `RowVerticalPadding = 8.dp` Flow'da **satır** düzeninin sabiti (`MediaVideoCard.kt:41`, kullanımı `VideoCardSkeleton.kt:98-99` `RowSkeleton`).
- fark: satır düzeninin sabiti yığın karta uygulanmış; iki kart arası ritim bizde 16 dp, Flow'da 24 dp.
- öneri: yığın kartta dikey dolguyu kaldır, alt dolguyu 12 dp yap — kaynak: `VideoCardStacked.kt:53` + `:82`.

### Rozet iç boşluğu ve şerit thumbnail ölçüsü kopyalanan dosyanın kendi iddiasıyla çelişiyor · KUCUK
- biz: `VideoCardThumbnail.kt:48` `BadgePadding = 8.dp` (KDoc `:41` "sağ altta süre rozeti 8 dp içeride" diyerek bunu Flow'un ölçüsü sayıyor); `ContinueWatchingShelf.kt:147-151` `VideoCardThumbnail`'e `cornerRadius` verilmiyor → varsayılan 16 dp (`VideoCardThumbnail.kt:74`) ve gradyan örtü yok.
- upstream: `references/flow/.../MediaThumbnail.kt:31` `BadgePadding = 6.dp` (rozet `:88-95` bu değerle); `references/flow/.../ui/components/home/ContinueWatchingShelf.kt:216-233` `shapes.medium` (12 dp) + `thumbnailGradientOverlay()` + rozet `padding(4.dp)`.
- fark: rozet 8 vs 6 dp, şerit thumbnail köşesi 16 vs 12 dp, şeritte rozet okunurluğu için gradyan örtü eksik.
- öneri: `BadgePadding`'i 6 dp'ye çek, şerit kartında `cornerRadius = 12.dp` ver ve `thumbnailGradientOverlay()` ekle — kaynak: `MediaThumbnail.kt:31`, `ContinueWatchingShelf.kt:216-233` (`thumbnailGradientOverlay` zaten bizde var: `FlowInteractionModifiers.kt:80-104`).

### Künye satırı tek satırda kesiliyor (Flow yığın kartta 2 satıra izin veriyor) · KUCUK
- biz: `VideoCardStacked.kt:119` `maxLines = 1`.
- upstream: `references/flow/.../card/VideoCardStacked.kt:164` `maxLines = if (dense) 1 else 2`.
- fark: uzun kanal adı + tarih bizde ellipsis oluyor; üstelik satırın sağında 40 dp "listeye ekle" düğmesi (`EytbRoot.kt:834-849`) alanı daralttığı için kesilme daha erken başlıyor.
- öneri: yoğun olmayan kartta `maxLines = 2` kullan — kaynak: `VideoCardStacked.kt:164`.

### `animateMediaListItem` sabitleri Flow'unkinden farklı ve iki düzen arasında tutarsız · KUCUK
- biz: `FlowInteractionModifiers.kt:39-41` `ITEM_FADE_IN_MILLIS = 180`, `ITEM_FADE_OUT_MILLIS = 120`, `ITEM_PLACEMENT_DAMPING = 0.9f`; kullanım yalnız **liste** düzeninde (`EytbRoot.kt:771`, `:786`), ızgarada hiç (`:706-750` modifiyersiz).
- upstream: `references/flow/.../ui/components/shared/FlowInteractionModifiers.kt:116-130` `300 / 200 / 0.8f`; ana feed'de **hiç kullanılmıyor** (`HomeFeedGrid.kt:107-116` kartlar modifiyersiz), yalnız Geçmiş (`HistoryComponents.kt:222`, `:251`) ve çalma listesi (`PlaylistDetailList.kt:126`).
- fark: kopyalanan dosyanın sabitleri sessizce değişmiş ("hareket aynı" diyen KDoc yanlış) ve feed'de kullanım yeri upstream'den farklı.
- öneri: sabitleri Flow'un değerlerine çek (300/200/0.8) ya da feed'deki kullanımı kaldır; ikisinden biri seçilip iki düzen eşitlenmeli — kaynak: `FlowInteractionModifiers.kt:116-130`.

### 30 saniyelik saat tiki feed'in tamamını yeniden çiziyor · KUCUK
- biz: `EytbRoot.kt:532-538` `var now … delay(30_000L); now = container.now()` ve `now` her karta parametre olarak geçiyor (`:654`, `:716`, `:733`, `:767`, `:782`), yani tick tüm `ChildFeed`'i geçersizleştiriyor.
- upstream: `references/flow/.../card/VideoCardStacked.kt:149-166` — künye satırı yaşı kompozisyon anında (`videoMetadataLine`) hesaplıyor, feed düzeyinde bir saat tiki yok; yeniden çizim yalnız durum değişiminde.
- fark: yaş etiketini canlı tutmak için bütün liste feda edilmiş.
- öneri: `now`'u yalnız `FreshnessStrip`'e (ve gerekliyse kart künyesine ayrı bir composable olarak) ver, feed gövdesini okumadan geçir.

### Tekilleştirme yok: yinelenen video kimliği gelirse keyed liste çöker · KUCUK
- biz: `EytbRoot.kt:566-572` `fetched.flatMap { … }` sonucu hiç süzülmeden `:586`'da `videos`'a yazılıyor, `:763`/`:778` `key = { it.videoId.value }` ile çiziliyor. Aynı kimlik iki kez gelirse `LazyColumn` `IllegalArgumentException: Key … was already used` atar ve **bütün feed** ölür. (Allowlist `Set` olduğu için `ParentStore.kt:200-206` kanal tekrarı üretmiyor; risk kaynağın kendi sayfasında tekrardır.)
- upstream: `references/flow/.../ui/screens/home/HomeUiStateNormalization.kt:6-24` — `withUniqueLazyContent()` çizimden önce `videos.distinctByNonBlankKeyOrSelf(Video::id)` yapıyor; testi de var (`app/src/test/.../HomeUiStateDeduplicationTest.kt`). Şeritteki karşılığı `ContinueWatchingShelf.kt:71-73`.
- fark: onlar keyed listeye girmeden tekilleştiriyor, biz kaynağa güveniyoruz.
- öneri: `collected = fetched.flatMap { … }.distinctBy { it.videoId }` — dosya olarak `HomeUiStateNormalization.kt:6-24` kopyalanabilir.

### `runCatching` iptali yutuyor (bugün etkisiz, yarın tuzak) · KUCUK
- biz: `EytbRoot.kt:568` `runCatching { container.content.latestUploads(channel, max = FEED_PAGE_SIZE) }`; `CancellationException` de bir `Throwable` olduğu için "kanal hatası" sayılıyor ve `failures` listesine giriyor (`:572`). Bugün görünür etkisi yok: `withContext` dönüşünde iptal yeniden atıldığı için `:586-594` arası durum yazımları çalışmıyor — ama bu, araya konacak ilk `catch`/yazımla sessiz bir hataya dönüşür.
- upstream: `references/flow/.../ui/screens/home/HomeFeedLoader.kt:418-422` — `catch (cancellation: CancellationException) { throw cancellation }` **önce**, genel `catch` sonra (`settleWithoutFeed(error = …)`).
- fark: onlar iptali yeniden atıyor, biz onu sıradan bir hata gibi topluyoruz.
- öneri: `runCatching` yerine `catch (e: CancellationException) { throw e } catch (e: Exception) { … }` — kaynak: `HomeFeedLoader.kt:418-422`.

---

## Meşru sapmalar (bulgu değil)

- **Şerit listenin başında.** Flow şeritleri ilk tam satırdan **sonra** koyuyor (`HomeFeedRow.kt:30-45`, gerekçe: tam satır kaplamayan satır üst sırada delik bırakır). Bizim şerit her zaman `maxLineSpan`/tam genişlik ve index 0'da (`EytbRoot.kt:699`, `:750`); delik oluşmuyor, "önce geriye bak" ürün kararı (ticket 12).
- **Şeritte tekilleştirme yok** (`ContinueWatchingShelf.kt:110` vs Flow `ContinueWatchingShelf.kt:71-73`): bizim `WatchStore` zaten `(profil, videoId)` ile anahtarlı (`WatchStore.kt:41`, `:111-113`), aynı video iki satır olamaz.
- **Avatar, ⋮ menüsü, beğeni/paylaş düğmeleri, "izlendi" işareti, co-watch yok.** Kapsam kararı (ADR-0005 kural 1, `VideoCardStacked.kt:30-34` KDoc'u); kartın kopyalanan geometrisi bunlar olmadan da korunuyor.
- **Izgara sabit 2 sütun** (`EytbRoot.kt:695` `GridCells.Fixed(GRID_COLUMNS)`) — Flow sütun sayısını genişlikten türetiyor (`FeedGridPlan.kt:91-128` `feedGridPlanFor`, `FeedGridLayout.kt:52-77`). Telefon hedefi için sabit; tablet/landscape'te kart 16:9 olarak çok büyür, bilinçli.
- **"Yeni videolar" düğmesi kaydırınca kendiliğinden kayboluyor**, Flow yana kaydırmayla kapatıyor (`FlowNewItemsButton.kt:52-96`). Bizim görünürlük koşulu liste konumuna bağlı olduğu için elle kapatma ölü özellik olurdu (`FlowNewItemsButton.kt:30-36` KDoc'u).
- **Skeleton yerine spinner** (`EytbRoot.kt:661-665` vs `HomeFeedBody.kt:204-217` `FeedGridSkeleton`): Flow'un iskeleti `SkeletonSurface`/`ShimmerBone` altyapısına dayanıyor (`SkeletonPulse.kt:103-110`, `ShimmerLoading.kt:141-151`), bizde o altyapı yok. "Eksik davranış" olarak sayılabilir ama kopyalama maliyeti tek dosyadan büyük; aşağıda "kopyalanabilir kod" olarak duruyor.
- **Sayfalama/`load more` yok.** Feed kanal başına tek tur (`FEED_PAGE_SIZE = 25`, `EytbRoot.kt:88`, `:568`); Flow'un `HomeLoadMore*`, `footerMinVideos`, "daha fazla yüklenemedi" satırları (`HomeFeedGrid.kt:145-175`) karşılıksız. 5-10 kanallık allowlist'te ürün kararı.
- **`isShort` filtresi yok** (`WatchProgress.kt:24-30`, `:36-47`): `VideoStreams` shorts bilgisini taşımıyor, tahmin yazılmıyor.
- **Thumbnail adresi `videoId`'den kuruluyor** (`ContinueWatchingShelf.kt:193-194` `watchThumbnailUrl`) — `WatchRow` künye saklamıyor (`WatchProgress.kt:31-36`); ADR-0001 içerik yolu hakkında, görsel adres bunun dışında ve `:184-192` KDoc'unda gerekçeli.

---

## Kopyalanabilir kod (dosya + satır)

1. `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/home/HomeUiStateNormalization.kt:6-24`
   — çizimden önce tekilleştirme + değişmemiş listeyi kimlikle koruma (`===` kontrolü). 19 satır, veri modeli bağımsız.
2. `references/flow/.../ui/components/shared/card/VideoCardState.kt:76-110`
   — tek store + `derivedStateOf` ile kart başına ilerleme. Bizim `WatchStore`'a uyarlanabilir (anahtarlar hazır: `WatchStore.kt:41`).
3. `references/flow/.../ui/components/shared/SkeletonPulse.kt:82-110` + `ShimmerLoading.kt:141-151`
   — **tek** `rememberInfiniteTransition` saati: 12 iskelet kartı 12 animasyon değil 1 animasyon oluyor. Spinner'ın yerine iskelet konacaksa önce bu.
4. `references/flow/.../ui/components/shared/FeedGridSkeleton.kt:19-57` + `card/VideoCardSkeleton.kt:30-118`
   — iskeletin **kartın birebir ölçüsüyle** çizilmesi (`stackedThumbnailShape`, `DenseTextTopPadding`, `TitleLineHeight`), yani gerçek kart geldiğinde zıplama olmaması.
5. `references/flow/.../ui/screens/home/HomeFeedGrid.kt:88-101` + `:180`
   — `contentType` + tip enum'u; bizim üç tipimize (`kart`/`başlık`/`şerit`) birebir uyar.
6. `references/libretube/app/src/main/java/com/github/libretube/ui/extensions/SetFormattedDuration.kt:7-14`
   — süre/shorts/canlı/upcoming ayrımının tek satırlık tablosu; bizim `formatDuration` (`EytbFormat.kt:15-25`) yalnız sayı üretiyor.
7. `references/flow/.../ui/screens/home/HomeFeedLoader.kt:418-422`
   — iptali yeniden atan iki `catch` sırası; `runCatching` kullanan her yerde geçerli.

---

## Kapsam ve doğrulayamadıklarım

- **Çalıştırma yok.** Hiçbir bulgu cihazda/emülatörde doğrulanmadı; hepsi kaynak okuması. Özellikle "ilk karede boş durum" ve "kaydırma sırasında tam feed yeniden çizimi" iddiaları Compose'un yeniden kompozisyon semantiğine dayanıyor, ölçümle (Layout Inspector / `Recomposition` sayacı) teyit edilmedi.
- **Flow'un kart tarafı çok dallı.** `MediaVideoCard`/`VideoCardStacked` içinde `showChannel`, `fullBleed`, `useInternalPadding`, d-pad, DeArrow, `VideoCardPreferences` dalları var; ben yalnız bizde karşılığı olan dalları (yığın, yoğun, yığın-ölçüleri, künye satırı) karşılaştırdım. Satır düzeni (`VideoCardLayout.Row`) bizim `MediaRow.kt` ile karşılaştırılmadı — ayrı alan.
- **LibreTube yalnız iki eksende kullanıldı** (rozet metni, satır tipi). Feed'i RecyclerView + paging ile kuruyor; bizim Compose/Lazy yapısıyla satır satır karşılaştırılabilir bir karşılığı yok, bu yüzden "upstream: LibreTube" diye işaretlenen tek bulgu süre rozeti.
- **NewPipe'ın kart/feed UI'ı incelenmedi** (referans kopyada Compose değil; `StreamInfoItem.duration = -1` sözleşmesi için yalnız `data-extractor` üzerinden dolaylı kullanıldı).
- **`RemoteImage`'ın eşzamanlılık davranışı** (kaydırırken bileşimden çıkan kartın HTTP isteğinin iptal edilememesi, `RemoteImage.kt:44-76`) not edildi ama ölçülmedi; Flow karşılığı Coil olduğu için birebir satır karşılaştırması yapılamadı — bu yüzden bulgu listesine alınmadı, yalnız burada anılıyor.
