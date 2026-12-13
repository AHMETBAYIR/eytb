# Parite denetimi · Arama

Salt-okunur denetim. Bizim taraf: `app/src/main/kotlin/dev/eytb/SearchScreen.kt`,
`index-room/src/main/kotlin/dev/eytb/index/room/{VideoSearch,IndexDao,VideoEntity,Mapping,RoomVideoSearchIndex}.kt`,
`data-index/src/main/kotlin/dev/eytb/index/TurkishFold.kt`.

Upstream anlık görüntüsü (bu repodaki `references/` kopyaları):

- **Flow** — `ui/screens/search/{SearchScreen,SearchScreenState,SearchResultsBody,SearchViewModel}.kt`,
  `ui/components/search/SearchTopBar.kt`, `ui/components/shared/FlowSearchField.kt`.
  Karşılaştırılabilir tek tam ekran budur; bizim ekran da Flow bileşenleriyle kurulmuş.
- **NewPipe** — `fragments/list/search/SearchFragment.java` (ağ araması; sorgu kuralları,
  klavye, sayfalama, sonuç listesi davranışı için), `database/subscription/SubscriptionDAO.kt`
  (yerel listeyi *kanal adına* göre süzen tek upstream örneği).
- **LibreTube** — bu anlık görüntüde `ui/screens/SearchScreen.kt` **yok**; karşılığı
  `ui/fragments/SearchResultFragment.kt` + `ui/models/SearchViewModel.kt` (View sistemi,
  paging). Yalnız yükleme/hata durumu için kullanıldı.

Not: ne NewPipe ne LibreTube bir **yerel FTS** araması taşıyor (repoda `@Fts4`/`MATCH` yok),
Flow da aramayı sunucuya bırakıyor. Yani "FTS4 kullanımı" ekseninde birebir upstream yok;
karşılaştırma **sorgu kuralları + liste davranışı** üzerinden yapıldı, FTS4'ün kendisi
yalnız bizim tasarımımız olarak işaretlendi (aşağıda "Meşru sapmalar").

---

## Bulgular

### Sorgu istisnası yakalanmıyor: arama yolunda hata durumu yok · ORTA
- biz: `app/src/main/kotlin/dev/eytb/SearchScreen.kt:102-117` — `LaunchedEffect` gövdesi
  `withContext(Dispatchers.IO) { container.search(query) }` çağırıyor; `try/catch` yok ve
  `SearchState`/`SearchPage` içinde bir hata durumu **tanımlı değil**
  (`index-room/.../VideoSearch.kt:71-86` yalnız Idle/NoChannels/Preparing/NothingFound/Results).
  Sorgu ne atarsa atsın (bozuk/kilitli indeks dosyası; `IndexDao.kt:106`'daki
  `channel_id IN (:channelIds)` listesinin bağlı parametre sınırına (Android 11 ve altında
  SQLite < 3.32 → 999) çarpması) istisna `LaunchedEffect` kapsamından kaçar — yani **çöker**;
  ekranda ne bir hata cümlesi ne de yeniden deneme yolu var.
- upstream: `references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/search/SearchResultsBody.kt:167-186`
  — aynı `when` içinde önce `LoadState.Loading` (skeleton), sonra
  `LoadState.Error && itemCount == 0` → `FlowErrorState(error = …, onRetry = pagingItems::retry)`,
  sonra boş, en son içerik. NewPipe aynı işi `SearchFragment.java:851-905` + `onItemError`
  üzerinden snackbar'a çeviriyor.
- fark: onlarda "sorgu patladı" bir **ekran durumu**; bizde yakalanmamış bir istisna.
- öneri: `SearchState.Failed(message)` ekle ve çağrıyı `runCatching` ile sar; ekran dallanmasına
  hata + "Yeniden dene" dalı koy — `SearchResultsBody.kt:167-186` sıralaması birebir kopyalanabilir.

### Yeni sorguda liste başa dönmüyor · ORTA
- biz: `app/src/main/kotlin/dev/eytb/SearchScreen.kt:173-186` — `LazyColumn` **state
  parametresi almıyor**, yani Compose'un içindeki `rememberLazyListState()` kullanılıyor.
  Sorgu değişince `when` dalı yine `else` (Results) olduğu için aynı `LazyColumn` düğümü
  yeniden kullanılıyor ve `firstVisibleItemIndex` korunuyor: çocuk 40. satıra kaydırıp
  sorguyu değiştirdiğinde yeni sonuçlar 40. satırdan (ya da liste kısaysa en sondan) açılıyor.
- upstream: `references/flow/.../ui/screens/search/SearchScreen.kt:139-144` —
  `var scrolledForQuery by rememberSaveable { mutableStateOf<String?>(null) }` +
  `LaunchedEffect(uiState.query) { if (scrolledForQuery != uiState.query) { if (scrolledForQuery != null) gridState.scrollToItem(0) … } }`.
  NewPipe de aynı işi sorgu gönderilirken yapıyor: `SearchFragment.java:883`
  `infoListAdapter.clearStreamItemList()`.
- fark: onlar "yeni sorgu = yeni liste"yi açıkça kuruyor; bizde kaydırma konumu sorguya bağlı değil.
- öneri: `rememberLazyListState()` + son sorgulanan metni hatırlayan `LaunchedEffect` ile
  `scrollToItem(0)` — kaynak: `SearchScreen.kt:139-144`.

### IME "Ara" tuşu hiçbir şey yapmıyor · ORTA
- biz: `app/src/main/kotlin/dev/eytb/SearchScreen.kt:126-140` — `FlowSearchField` çağrısı
  `onSearch` **geçmiyor**; varsayılan `{}` (`app/src/main/kotlin/dev/eytb/ui/flow/ui/components/shared/FlowSearchField.kt:75`)
  ve tuşa bağlandığı yer `FlowSearchField.kt:123-124`
  (`KeyboardOptions(imeAction = ImeAction.Search)` + `KeyboardActions(onSearch = { onSearch() })`).
  Aynı dosyanın KDoc'u (`:66`) bu geri çağrının "klavyeyi kapatmak için" var olduğunu söylüyor —
  yani dokümante edilmiş ama **bağlanmamış** bir yol. Sonuç: tuşa basan çocuk hiçbir şey görmez,
  klavye sonuçların üstünde kalır.
- upstream: `references/flow/.../ui/components/search/SearchTopBar.kt:70` (`onSearch = onSearch`)
  → `FlowSearchField.kt:168` (`onKeyboardAction = { onSearch(state.text.toString()) }`) →
  `SearchScreen.kt:104-108` (`focusManager.clearFocus(force = true); keyboard?.hide()`).
  NewPipe: `SearchFragment.java:647-663` (editor action → `search(...)`, `return true`) ve
  `SearchFragment.java:887` (`hideKeyboardSearch()` sorgu başında).
- fark: onlarda "ara" tuşu aramayı kapatır ve klavyeyi indirir; bizde tuş ölü.
- öneri: `onSearch = { keyboardController?.hide(); focusManager.clearFocus() }` geç —
  kaynak: `SearchScreen.kt:104-115`.

### Boş durum, sorgu boş değilken de gösteriliyor · ORTA
- biz: `app/src/main/kotlin/dev/eytb/SearchScreen.kt:94-95` — `text` **`rememberSaveable`**,
  `page` ise düz **`remember`**; ekran dallanması `SearchScreen.kt:148`
  (`current == null || current.state is SearchState.Idle -> FlowEmptyState("Ne izlemek istiyorsun?")`).
  Ekran yeniden kurulduğunda (döndürme, tema değişimi, süreç ölümü sonrası geri dönüş) metin
  "kilic" olarak geri gelir, `page` `null`'dır → alanın içinde "kilic" yazarken altında
  "Ne izlemek istiyorsun?" okunur. Aynı dal, tek harflik sorguda da (`TurkishFold.kt:74-83`
  2 karakterden kısa parçaları atıyor) sonuçları silip yerine aynı boş mesajı koyuyor.
- upstream: `references/flow/.../ui/screens/search/SearchScreenState.kt:160-171` — alan
  ViewModel'deki sorgudan tohumlanıyor (`restoredQuery` → `TextFieldState(initialText = …)`,
  `submittedQuery = restoredQuery`), yani metin ile gösterilen durum hiç ayrışmıyor; arada
  `SearchResultsBody.kt:167-169` yükleme iskeleti var.
- fark: onlarda geri dönüş "sorgu + sonuç" ikisini birlikte getirir; bizde metin gelir, durum gelmez.
- öneri: `page == null && VideoSearch.isSearchable(text.text)` iken boş durum değil yükleme
  göster; Idle'ı **yalnız** `text.text.isBlank()` için ayır — kaynak: `SearchResultsBody.kt:167-186`.

### Kanal adı aranamıyor: FTS yalnız başlığı indeksliyor · ORTA
- biz: `index-room/src/main/kotlin/dev/eytb/index/room/VideoEntity.kt:137-143` — FTS tablosunun
  tek sütunu `title_folded`; `IndexDao.kt:106` yalnız `video_fts MATCH` ile süzüyor. Kanal adı
  `channel` tablosunda (`ChannelEntity.kt:20-25`) ama indekse hiç girmiyor.
  "Lezzet Okulu" kanalının "Ev Yapımı Pasta" videosu, çocuk **"lezzet"** yazınca bulunamıyor.
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/subscription/SubscriptionDAO.kt:27-33`
  — yerel abonelik listesini süzen sorgu **ad üzerinden**: `WHERE name LIKE '%' || :filter || '%'`.
  Ağ tarafında da NewPipe/LibreTube/Flow sonuç listesinde kanal bir **sonuç türü**
  (`SearchResultItem.ChannelResult`, `SearchType.CHANNELS`).
- fark: onlarda adla bulmak listelenen şeyin parçası; bizim indeks adı hiç görmüyor.
- öneri: `video_fts`'e ikinci sütun (`channel_name_folded`, yazma yolunda
  `Mapping.kt:110`'un yanında) veya allowlist adlarında `LIKE` ile eşleşen kanalların videolarını
  öne alan ikinci bir sorgu; şema değişikliği indeks önbellek olduğu için
  (`EytbIndexDatabase.kt:14-20`) migration gerektirmiyor.

### 100 satırda sessiz kesme: "daha fazla" yok, iddia yanlış · ORTA
- biz: `index-room/.../VideoSearch.kt:149-154` — `DEFAULT_LIMIT = 100`, KDoc'u aynen
  "çocuk kaydırırken 'daha fazla' diye bir şey yok, liste baştan sona gerçek" diyor; `IndexDao.kt:107-108`
  `ORDER BY v.uploaded_at DESC, v.id DESC LIMIT :limit`. Eşleşme 100'ü aşarsa liste tarihe göre
  kesiliyor ve ekranda (`SearchScreen.kt:173-186`) bunu söyleyen tek bir iz yok — "baştan sona
  gerçek" iddiası tam da bu durumda yanlış.
- upstream: `references/newpipe/.../SearchFragment.java:941` (`subscribe(this::handleNextItems, …)`)
  + `:1130-1155` — sonraki sayfa geldikçe listeye **ekleniyor**; Flow aynı işi
  `PagingConfig(pageSize = 20, prefetchDistance = 6)` ile yapıyor (`SearchViewModel.kt:112-125`).
- fark: onlarda liste "o ana kadar yüklenen"dir ve kaydırdıkça büyür; bizde 100'de biter ve bitmez.
- öneri: ya `LIMIT+1` çekip "daha fazla sonuç var" satırı göster, ya da KDoc'u düzeltip kesmeyi
  görünür kıl; sayfalama gerekirse `uploaded_at, id` imleci (`IndexDao.kt:79`) zaten var.

### İndeks taraması ilerlerken açık arama ekranı tazelenmiyor · KÜÇÜK
- biz: `app/src/main/kotlin/dev/eytb/SearchScreen.kt:102` — etkinin anahtarı
  `(text.text, revision)`; `revision` yalnız ebeveyn yazmalarında artıyor
  (`AppContainer.kt:264`, `AppContainer.kt:1369-1371` `bump()`). Taramanın kendi sürümü
  `sweepRevision` (`AppContainer.kt:631-636`) ise **yalnız** `IndexSweepSection.kt:51`'de okunuyor.
  Çocuk aramayı açık tutarken indeks doluyorsa, alt satırda "indeks henüz tamamlanmadı" yazar ama
  yeni videolar kendiliğinden gelmez; çocuğun tuşa dokunması gerekir.
- upstream: `references/flow/.../ui/screens/search/SearchViewModel.kt:100-132` — `_searchKey`
  ve filtre demeti `combine(...).distinctUntilChanged().flatMapLatest { Pager(...) }` ile
  bağlı: girdilerden biri değişince sonuç akışı **kendiliğinden** yeniden kurulur.
- fark: onlarda sonuç kümesini besleyen her girdi akışa bağlı; bizde "indeks doldu" bilgisi
  arama ekranının girdisi değil.
- öneri: `LaunchedEffect(text.text, revision, container.sweepRevision)` — tek satır.

### Klavye açılışı yalnız `requestFocus`'a bağlı; `keyboard?.show()` yok · KÜÇÜK
- biz: `app/src/main/kotlin/dev/eytb/SearchScreen.kt:91-92` — `LaunchedEffect(Unit) { runCatching
  { focusRequester.requestFocus() } }`. `runCatching` odak isteği ilk karede henüz bağlı
  olmayan `FocusRequester`'a çarparsa sessizce yutuyor ve **yeniden deneme yok**; ayrıca klavye
  hiç açıkça istenmiyor (`LocalSoftwareKeyboardController` bu dosyada hiç kullanılmıyor).
- upstream: `references/flow/.../ui/screens/search/SearchScreen.kt:110-115` — `runCatching {
  focusRequester.requestFocus() }` + **`keyboard?.show()`**, ve aynı blok `showResults`
  değiştikçe yeniden çalışıyor (`:104`). NewPipe: `SearchFragment.java:704-709`
  (`SoftwareKeyboardControllerCompat(...).show()`), karşıtı `:711-716` (`hide()` + `clearFocus()`).
- fark: odak isteği tek denemelik ve klavye açıkça istenmiyor; onlarda ikisi ayrı ayrı garanti ediliyor.
- öneri: `LaunchedEffect(Unit)` içinde `focusRequester.requestFocus()` + `keyboard?.show()` —
  kaynak: `SearchScreen.kt:110-115`.

---

## Meşru sapmalar (bulgu değil)

- **Ağ araması, öneri, yazarken tamamlama, filtre çipleri, "son aramalar" yok** — ADR-0003
  (arama yalnız yerel indeks) ve `SearchScreen.kt:64-72` (arama geçmişi bilinçli tutulmuyor).
  Flow'un `SearchSuggestionsPanel`, `SearchFilterBar`, `SearchCorrectionRow` blokları bu yüzden
  karşılaştırma dışı; NewPipe'ın "did you mean" düzeltmesi de (`SearchFragment.java:1100-1130`)
  sunucu verisi gerektiriyor.
- **Sonuç sıralaması `uploaded_at DESC, id DESC`** (`IndexDao.kt:107`) — onlarda sıra sunucunun
  alaka sırası; bizde alaka skoru yok, tarih var. `uploaded_at` `NULL` olabilir
  (`VideoEntity.kt:22-27`, `:76-77`) ve bu bilinçli: NULL'lar sonda. FTS4'ün `matchinfo`'suyla alaka
  sırası kurmak mümkün ama ADR-0003'ün kapsamı dışında bir ürün kararı.
- **Tek harflik sorgu aramıyor** (`TurkishFold.kt:74-83`, "2 karakterden kısa parçalar atılır") —
  FTS4 önek aramasında tek harf neredeyse tüm satırlarla eşleşir; upstream'de bu kural yok çünkü
  eşleştirmeyi sunucu yapıyor.
- **Vurgulama (highlighting) yok** — upstream'de de yok: Flow'un `RichTextHighlight`'ı sunucunun
  işaretlediği aralıklar için (`data/model/RichText.kt:57-66`) ve arama sonucu satırında
  kullanılmıyor; NewPipe yalnız **düzeltme önerisini** kalın/italik yazıyor
  (`SearchFragment.java:1106-1112`). Ayrıca bizim eşleşme katlanmış gölge sütunda
  (`Mapping.kt:110`), yani eşleşme aralığı gösterim metnine taşınamaz — vurgulama istenirse
  `offsets()` fonksiyonuyla katlanmış metinde aralık çıkarılıp orijinal başlığa geri eşlenmeli.
- **`@Fts4` + harici içerik + katlanmış gölge sütun** — repodaki hiçbir upstream'de yerel FTS yok
  (NewPipe/LibreTube `MATCH`/`@Fts4` içermiyor), dolayısıyla bu eksende parite değil tasarım
  karşılaştırması yapılabilir. `TurkishFold`'un yazma ve sorgu yolunda aynı fonksiyon olması
  (`Mapping.kt:110` ↔ `TurkishFold.kt:74`) doğru kurulmuş; `AND` yasağı
  (`TurkishFold.kt:60-73`) cihazda ölçülmüş ve testlerle kilitli.

---

## Kopyalanabilir kod

| Ne | Kaynak aralık | Neden bizde işe yarar |
|---|---|---|
| Yükleme → hata → boş → içerik sıralaması | `references/flow/.../ui/screens/search/SearchResultsBody.kt:160-190` | Bizim `when` (`SearchScreen.kt:147-188`) yükleme ve hata dalını atlıyor; sıralama doğrudan kopyalanabilir. |
| Yeni sorguda başa dönme | `references/flow/.../ui/screens/search/SearchScreen.kt:139-144` | 6 satır; `rememberSaveable` ile geri dönüşte de doğru davranıyor. |
| Klavye/odak çifti | `references/flow/.../ui/screens/search/SearchScreen.kt:104-115` | `requestFocus` + `keyboard?.show()` + `clearFocus` + `hide()` tek blokta. |
| Sorgu gönderme sırası | `references/newpipe/.../SearchFragment.java:851-905` | `trim()` → boş kontrolü → listeyi temizle → klavyeyi indir → yükle; bizim debounce yolunda eksik olan "niyet bildirimi" adımı. |

---

## Kapsam / doğrulanamayanlar

- **Çalıştırma yok**: hiçbir Gradle görevi, `adb`, emülatör veya cihaz testi koşulmadı
  (`LocalFtsIndexDeviceTest` yalnız okundu). Bulgular kaynak okumasına dayanıyor.
- **`androidTest` iddiaları doğrulanmadı**: gerçek SQLite'ta `MATCH`/trigger davranışı bu
  ortamda kanıtlanamaz; `VideoSearchTest`'in FTS4 taklidi (`index-room/src/test/.../VideoSearchTest.kt:369-391`)
  gerçek motor değil.
- **`VideoSearch.kt:15` var olmayan bir testi işaret ediyor** (`VideoSearchNoNetworkTest`); ağ
  yasağını fiilen `SearchSqlContractTest` kilitlemiş durumda. Bulgu sayılmadı (upstream
  karşılığı olan bir davranış değil, bizim doküman kaymamız) — ayrı iş olarak not edilmeli.
- **LibreTube `ui/screens/SearchScreen.kt` bu anlık görüntüde yok**; LibreTube yalnız
  yükleme durumu için (`ui/fragments/SearchResultFragment.kt:83-92`) kullanıldı.
- **`index-room/build/` altındaki KSP çıktısı** okunmadı; SQL cümleleri `@Query`
  anotasyonlarından ve `SearchSqlContractTest`'in iddialarından alındı.
