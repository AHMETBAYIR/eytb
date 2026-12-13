# Handoff — ticket 26 (arama arayüzü): kablolama

Bu dosya **başka bir ajanın elindeki `EytbRoot.kt` / `EytbChrome.kt` / `AppContainer.kt`
dosyalarına** uygulanacak yamayı taşır. Arama ekranının kendisi hazır ve derleniyor; burada
yalnız "hangi satır nereye" var.

Yama **f55b4f1 + çalışma ağacı** üzerinde üretildi (13 Aralık 2026). Satır numaraları
kayabilir; `oldText` parçaları arama için yeterince uzun tutuldu.

## Tek cümle

Arama bir sekme değil: `İzle` başlığındaki hap dokununca `Screen.Search` durağı açılıyor,
sorgu **yalnız yerel FTS4 indeksine** gidiyor (`AppContainer.search` → `:index-room`),
sonuçlar aktif profilin **allowlist'i ile SQL'de** süzülüyor.

## Yeni dosyalar (yama gerekmez)

| Dosya | Satır | Ne |
|---|---|---|
`index-room/…/room/VideoSearch.kt` | 160 | Sorgu yolu: `SearchStore` + `VideoSearch` + beş durum (`Idle/NoChannels/Preparing/NothingFound/Results`) |
`index-room/…/room/search/VideoSearchTest.kt` | 384 | Katlama turu, örtük AND, profil sınırı, allowlist düşmesi, boş sorgu |
`index-room/…/room/search/SearchSqlContractTest.kt` | 192 | Üretilen SQL'in allowlist süzgeci + "ağ yok" yapı testi |
`app/…/SearchScreen.kt` | 301 | Ekran (250 ms debounce) + `EytbSearchEntry` (başlıktaki hap) |
`app/…/ui/flow/…/shared/FlowSearchField.kt` | 155 | Flow'dan kopya arama alanı (`docs/ATTRIBUTION.md` satırı eklendi) |

## 1. `app/build.gradle.kts` — modül bağımlılığı

```diff
     // PIN doğrulama, deneme merdiveni ve yeniden kilitlenme kuralları (ADR-0004).
     // `:auth` Android'siz saf Kotlin; buradaki tek işi SharedPreferences adaptörü.
     implementation(project(":auth"))
+
+    // **Yerel arama indeksi** (ticket 06 · 26, ADR-0003): Room/FTS4 deposu ve arama sorgusu.
+    // Kotlin tarafındaki arayüz `:data-index`'te (Android'siz test edilir), Room uyarlaması
+    // burada. `:index-room` ağ modüllerine bağlı **değil**, yani arama yolu ağa çıkamaz.
+    implementation(project(":index-room"))
```

## 2. `index-room/build.gradle.kts` — `implementation` → `api`

```diff
-    implementation(libs.androidx.room.runtime)
+    // `api`, `implementation` değil: `EytbIndexDatabase` **açık** bir tip ve `RoomDatabase`'ten
+    // türüyor. `implementation` ile tutulduğunda `:app` bu üst tipi göremiyor ve
+    // "Cannot access 'RoomDatabase' which is a supertype" hatası veriyor (ölçüldü).
+    api(libs.androidx.room.runtime)
```

## 3. `AppContainer.kt` — yeni yüzey

`playlistJournal` alanının **hemen altına** (yeni bölüm başlığıyla):

```kotlin
    // ------------------------------------------------------- yerel arama indeksi (06 · 26)

    private val indexDb: dev.eytb.index.room.EytbIndexDatabase by lazy {
        dev.eytb.index.room.EytbIndexDatabase.open(context)
    }

    val index: dev.eytb.index.room.RoomVideoSearchIndex by lazy {
        dev.eytb.index.room.RoomVideoSearchIndex(indexDb)
    }

    val videoSearch: dev.eytb.index.room.VideoSearch by lazy {
        dev.eytb.index.room.VideoSearch(
            store = dev.eytb.index.room.RoomSearchStore(indexDb.indexDao()),
            allowList = { store.allowlistIds() },
            status = { index.status() },
        )
    }

    fun search(text: String): dev.eytb.index.room.SearchPage = videoSearch.search(text)
```

Gerekçeler (KDoc'ları dosyada):
- **`lazy`**: arama ekranı açılmadan dosya açılmaz.
- **Tedarikçi, değer değil**: `allowList`/`status` her sorguda taze okunuyor; yoksa "kanal
  çıkarılınca sonuçlar anında düşer" maddesi bir sonraki açılışa sarkardı.
- **`index`**: arka plan doldurma (ticket 29) yazma tarafını buradan alacak.
- `AppContainer` **ağ nesnesi geçirmiyor**: `VideoSearch` kurucusunda ağ parametresi yok.

## 4. `EytbRoot.kt` — dört küçük yama

### 4a. `Screen` sealed interface'ine durak

`data object Profiles : Screen` **ile** `data object Gate : Screen` **arasına**:

```kotlin
    /**
     * **Arama** (ticket 26) — sekme **değil**: `İzle` başlığındaki alandan açılan tam ekran
     * görünüm. Alt çubuk burada da görünür (kiosk yasağının arayüz karşılığı: çocuk hiçbir
     * ekranda "kilitli" kalmaz).
     *
     * Sorgu yalnız **yerel indekse** gider (`AppContainer.search` → `:index-room`), yani bu
     * durak ağa çıkan tek bir yol açmaz (ADR-0003).
     */
    data object Search : Screen
```

### 4b. `Screen.isChild` — kilidin kapsamı

```diff
         this is Screen.Tab ||
             this is Screen.ChannelVideos ||
             this is Screen.Player ||
-            this is Screen.PlaylistDetail
+            this is Screen.PlaylistDetail ||
+            this is Screen.Search
```

### 4c. `ChildFeed` — parametre + başlıktaki giriş

`ChildFeed` imzasına bir parametre:

```diff
 private fun ChildFeed(
     container: AppContainer,
     onOpen: (VideoSummary) -> Unit,
     onOpenVideo: (videoId: String, title: String) -> Unit,
+    onOpenSearch: () -> Unit,
     onSelectTab: (EytbTab) -> Unit,
 ) {
```

Çağrı yeri (`EytbTab.Watch -> ChildFeed(`):

```diff
                 onOpenVideo = { videoId, title ->
                     setScreen(Screen.Player(videoId, title, back = current))
                 },
+                // **Arama** (ticket 26): sekme değil, başlıktaki alandan açılan durak.
+                onOpenSearch = { setScreen(Screen.Search) },
                 onSelectTab = selectTab,
             )
```

Üst barın `actions` bloğu:

```diff
         actions = {
+            // **Arama girişi** (ticket 26): bir sekme değil, başlıkta bir alan. Bütçe
+            // rozetinin solunda; dokununca `Screen.Search` durağı açılıyor.
+            EytbSearchEntry(onClick = onOpenSearch)
             // Kalan bütçe rozeti: kalıcı tek bilgi (spec §3).
             EytbBudgetChip(remainingMinutes = container.usageToday().remaining?.value)
         },
```

### 4d. `Screen.Search` dalı

`Screen.Gate -> PinGateScreen(…)` bloğunun **hemen altına**:

```kotlin
        // **Arama** (ticket 26). Oynatma yolu değişmiyor: satıra dokunmak yine
        // `Screen.Player` → `EytbPlayerScreen` → kapı. Arama sonucu izin **değildir**
        // (ADR-0001); indeks yalnız "hangi videolar var" sorusunu cevaplıyor.
        Screen.Search -> EytbSearchScreen(
            container = container,
            onBack = { setScreen(Screen.Tab(EytbTab.Watch)) },
            onOpenVideo = { video ->
                setScreen(Screen.Player(video.videoId.value, video.title, back = Screen.Search))
            },
            onSelectTab = selectTab,
        )
```

`EytbChrome.kt` **değişmiyor**: ekran `EytbScreenScaffold(title = "Ara", onBack = …)` ile
çiziliyor, alan içeriğin ilk satırı. Başlıkta tam genişlik bir alan istenirse
`EytbSearchEntry` yerine `FlowSearchField` doğrudan `actions`'a konur — tek satır.

## 5. `docs/ATTRIBUTION.md` — kopya kaydı

`FlowSearchField.kt` satırı + "Flow'un arama ekranı neden kopyalanmadı" notu eklendi
(dosyanın sonunda, "Ticket 26 — Arama ekranı" başlığı). Elle eklenmesi gerekirse:

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/shared/FlowSearchField.kt` | `ui/flow/ui/components/shared/FlowSearchField.kt` | 155 |

## Doğrulama (bu iş teslim edilirken)

```
./gradlew :app:assembleDebug :app:assembleRelease        # yeşil
./gradlew :index-room:testDebugUnitTest :data-index:test # 67 + 30 test, yeşil
./gradlew :index-room:assembleDebugAndroidTest           # cihaz testi derleniyor
```

Cihaz testi **koşmadı** (cihaz başka bir ajanın): `LocalFtsIndexDeviceTest`'e ticket 26
vakaları eklendi (`arama_ekrani_profilin_allowlistine_gore_suzer`,
`kanal_allowlistten_cikinca_arama_sonucu_ayni_anda_duser`,
`uc_kelimeli_sorgu_gercek_fts4te_calisir`, `kismi_indeks_arama_sonucunda_isaretlenir`).
Cihaz boşalınca: `./gradlew :index-room:connectedDebugAndroidTest`.

## İndeks **boş** — ticket 29 gelene kadar görünecek şey

Bugün hiçbir kod `RoomVideoSearchIndex.track()` / `.store()` çağırmıyor (ticket 29'un tarama
durumu yok). Yani cihazda arama ekranı **her sorguda** "Kanallar hazırlanıyor" der ve alanın
altında "indeks henüz tamamlanmadı" yazar. Bu **doğru** ama eksik: indeks dolmadığı için
hiçbir şey bulunamaz. Ticket 29 indiğinde bu satırlar kendiliğinden "412 video"ya döner;
arama tarafında değişiklik gerekmez (`IndexStatus.partial` zaten tek okuma noktası).

## Bu iş sırasında görülen, bana ait olmayan iki şey

1. **`lists/` modülü izlenmiyor** (`git status` → `?? lists/`) ve `settings.gradle.kts`'teki
   `include(":lists")` de commit edilmemiş. Worktree bu yüzden `:app` derleyemiyordu;
   modülü kopyalayıp `include` satırını ekledim. Commit'e girerken bu satırın da girmesi gerek.
2. **`app/…/Appearance.kt` KDoc'unda iç içe yorum:** ``(`ui/flow/…/card/*`)`` satırındaki
   `/*` Kotlin'de **yeni bir blok yorum açar** (yorumlar iç içe geçer) → "Unclosed comment",
   `LocalThumbnailQuality` çözülemiyor. Worktree'de `card/` yaparak düzelttim; asıl dosya
   hâlâ o hâlde derlenmiyorsa aynı tek karakter düzeltmesi gerek.
