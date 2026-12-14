# eytb — tablet, katlanabilir ve Android TV

Soru: eytb üç form faktöründe — **telefon**, **tablet (katlanabilir dahil)**, **Android TV** — *iyi* çalışsın diye ne gerekir ve **tam olarak ne değişmeli?**

ADR-0005 varsayılanı bu belgeye de uygulandı: hazır UI kodu varsa **kopyalanır** (GPL-3.0 kaynaklar için kaynak+lisans başlığı, `docs/ATTRIBUTION.md` satırı), sıfırdan yazmak yalnız kopyalanacak şey yoksa doğru cevaptır. Her öneri için üç satır zorunlu: **kopya kaynağı · karar · uyarlama listesi**.

---

## 0. Özet kararlar

| Konu | Karar | Tek satır gerekçe |
|---|---|---|
| İki panel (tablet) | **Kanallar + Listeler** çift panel; **Geçmiş, İzle, Ebeveyn tek panel** | Liste→detay ilişkisi olan iki sekme var; Geçmiş'te detay yok |
| Çift panel eşiği | nav **600 dp**, çift panel **~900 dp** (Kanallar) / **840 dp** (Listeler) | 840'ta detay paneli tek sütuna düşüyor — ölçüm §2.3 |
| `androidx.window` / `WindowSizeClass` | **eklenmez** | BOM'da `material3-adaptive` zaten var; `window` ayrı sürüm hattı (§2.4) |
| Katlanabilir menteşe (`FoldingFeature`) | **reddet** (v1) | Çift panel menteşeyi kendiliğinden ikiye böler; ayrı kod kazancı yok (§2.5) |
| TV gezinme modeli | **sol çekmece** (`androidx.tv.material3.NavigationDrawer`) | SmartTube ve YouTube TV çekmece kullanıyor (§3.2) |
| `androidx.tv:tv-material` | **1.0.1** alınır (1.1.0 değil) | 1.1.0 Compose 1.10.3 ister; BOM'umuz ui **1.9.4** (§3.4) |
| `TvLazyRow` / `TvLazyColumn` | **yok — kullanılamaz** | `tv-foundation:1.0.0` AAR'ında lazy sınıfı **hiç yok** (§3.4, ikili kanıt) |
| D-pad katmanı | **Flow'dan kopyala** (337 satır) | `FlowDpadFocus.kt` + `DpadReadThrough.kt` + `SettingsDpadFocus.kt` (§3.9) |
| SmartTube kodu | **kopyalanmaz** (davranış referansı) | Java + Leanback View dünyası, Compose'a taşınamaz (§3.2) |
| PIN (uzaktan kumanda) | **D-pad 3×4 tuş takımı** — zaten var | `PinScreens.kt:446-478` bugün `OutlinedButton` ızgarası (§3.7) |
| Ebeveyn formu (TV) | metin alanı **yok**: stepper + seçici + dosyadan içe aktarma | TV klavyesi 2 m'den işkence (§3.8) |
| Spec çelişkisi | **ADR gerekli** | `.scratch/eytb-v1/spec.md:152` Android TV'yi kapsam dışı sayıyor |

---

## 1. Yöntem, kanıt sınıfları

Belgede her iddia üç sınıftan birine girer ve sınıfı yazılıdır:

| Sınıf | Anlamı |
|---|---|
| **yerel** | Bu repoda `dosya:satır` — okundu, doğrulandı |
| **birincil-web** | Kaynak kod/depo artefaktı doğrudan indirildi (GitHub raw, Google Maven AAR/POM) |
| **ikinci el** | Doküman/ekran görüntüsü/AI bilgisi — dosya adı **verilmez**, verilse de doğrulanmamıştır |

`references/` altında SmartTube klonu **yok** (`references/` listesi: curbox, detoxdroid, dhizuku, flow, hmdm-android, invidious, libretube, newpipe, newpipeextractor, pinchflat, piped-backend, pipepipe, screen-time-fisch, tubearchivist, webview-kiosk, wizestream, youtubei-js, yt-dlp). Bu yüzden SmartTube dosya adları **GitHub'dan indirilen gerçek dosyalardan** geliyor (birincil-web), satır numaraları o indirilen dosyaya aittir.

---

# Bölüm 1 — Tablet / katlanabilir

## 2.1 Bugün ne var

| Parça | Bugünkü davranış | Kanıt (yerel) |
|---|---|---|
| Gezinme seçimi | `usesNavigationRail(maxWidth) = maxWidth >= 600.dp` | `app/.../EytbPaneScaffold.kt:32,41` |
| Ray genişliği | 80 dp, `fillMaxHeight`, kaydırılabilir | `app/.../EytbChrome.kt:196,199`; `EytbTheme.kt:87` |
| Izgara sütunu | 1 sütun `<600`, sonra `GridCells.Adaptive(272.dp)`, tavan **3** | `ui/flow/.../FeedGridLayout.kt:36,59,135-152` |
| Geniş marj | `<600` marj **0**; `600–839` marj 16; `≥840` marj 24 | `FeedGridLayout.kt:70-72,136-141` |
| Ölçüm yeri | Izgara **içerik alanının** genişliğini ölçüyor (ray çıktıktan sonra) | `EytbRoot.kt:926` |
| Ekran çerçevesi | tek `BoxWithConstraints` → `Row { ray; Column { üst bar; içerik; [alt bar] } }` | `EytbChrome.kt:450-470` |
| İçerik genişliği sınırı | **yok** — `EytbCard` `fillMaxWidth()` | `EytbChrome.kt:475-488` |

## 2.2 Bugün ne kırılıyor

### 600–840 dp arası: ray 80 dp ödüyor, sütun kazandırmıyor

Kritik ayrıntı: **iki eşik farklı şeyleri ölçüyor.** Gezinme kararı **pencere** genişliğine bakıyor (600), ızgara ise **içerik** genişliğine (600). Ray açıldığı an içerik 80 dp daralıyor, yani:

- `W ∈ [600, 680)` → ray **açık**, içerik `C = W − 80 ∈ [520, 600)` → `isCompact = true` → **tek sütun ve marj 0**.
- Sonuç: 600–679 dp arası bir tablette ekranın solunda 80 dp'lik ray, sağında **kenara yapışık tek sütun** liste. İki düzen birbirinden habersiz: raya 80 dp ödendi, karşılığında hiçbir sütun alınmadı ve 16 dp'lik kenar boşluğu da kayboldu (`CompactWindowSpacing.margin = 0.dp`, `FeedGridLayout.kt:70`).
- `W ≈ 680` → `C = 600` → ilk kez 2 sütun. Yani rayın gerçekten karşılık verdiği ilk genişlik **680 dp**, ticket 38'in yazdığı 600 değil.
- 3 sütun (tavan) ancak `C` iki hücre + olukları geçince geliyor: `C ≥ ~852` → **`W ≈ 920–936`** (`VideoCardDefaults.Inset` değerine bağlı; 24 dp geniş marj + 272 dp hücre aritmetiği). 840 dp'lik "large" sınırında hâlâ **2 sütun** var.

**Durum: ticket 54'te düzeltildi.** Karar (tek yer, `EytbPaneScaffold.kt` → `ContentInsets` +
`LocalContentInsets`): **sınıf, marj ve sütun sayısı pencere genişliğinde verilir; rayın 80 dp'si
(`railWidth`) yalnızca hücreyi daraltır.** Öteki seçenek — rayın maliyetini gezinme eşiğine eklemek
(ray ilk kez 680 dp'de) — 600 dp'de rayı kapatıyordu, oysa 600 dp "ray + iki sütun"un sığdığı yer:
600 − 80 − 8 = 512 dp içerik, iki 256 dp hücre, 16 dp marj. `Adaptive` yerine `Fixed` çiziliyor
çünkü `Adaptive` sütunu dar içerikten (520 dp) yeniden türetip kararı 1'e geri alıyordu. Kilit:
`FeedGridLayoutTest` (590 → 1, 600 → 2 + 16 dp marj, 932 → 3).

### >840 dp: tek sütun genişliyor, satır sayısı artmıyor

- Izgara tavanı 3 (`FeedGridLayout.kt:59`). 1280 dp'lik bir pencerede kart ~400 dp: thumbnail 16:9 olarak 225 dp yüksekliğinde dev bir pul. **Satır içi yoğunluk kazanılmıyor**, sadece kart büyüyor.
- `EytbCard` `fillMaxWidth()` olduğu için `Ebeveyn` formu 1200 dp genişliğinde tek kolon oluyor: `OutlinedTextField`'ler (`ParentScreen.kt:255,280,458,751,801,808,1042`) tam genişlik, "dakika" alanı 1100 dp. Okunabilir ölçü (reading measure) yok.
- `Geçmiş` (`HistoryTab.kt:152`) ve `Kanallar` (`ChannelsTab.kt:226`) `LazyColumn` satırları 1200 dp'ye yayılıyor: başlık solda, eylemler ekranın öbür ucunda.
- `PlaylistsTab` (`PlaylistsTab.kt:132`), `PlaylistDetailRoute` (`PlaylistDetailRoute.kt:142,157`) aynı: tek kolon, tam genişlik.
- Oynatıcı >840 dp'de sorun değil (video 16:9 zaten geniş) ama **jest katmanı** telefon yoğunluğu için elle ayarlanmış (`ui/flow/.../videoplayer/motion/PlayerGestureThresholds.kt:14-21` "the density the player's gestures were hand tuned on") — tablet yatayda kenar ölü bölgeleri (`PlayerDragGestures.kt:~233`) genişliğin sabit yüzdesi olduğu için orantılı büyüyor, kırılma yok.

## 2.3 Çift panel: hangi ekran, hangi eşik

M3 adaptive kuralı (bilinen doküman bilgisi, **ikinci el**): liste-detay ilişkisi olan içerik `600 dp` (medium) üstünde iki panele ayrılabilir; `material3-adaptive`'in `ListDetailPaneScaffold`'u bunu `PaneScaffoldDirective` ile yapar ve `ListDetailPaneScaffoldDefaults` sınıflara göre panel sayısını seçer. Bu bizim için **yeterli değil**, çünkü eşiği sınıf değil **detay panelinin sütun sayısı** belirlemeli.

| Ekran | Liste nedir | Detay nedir | Çift panel? | Eşik | Gerekçe |
|---|---|---|---|---|---|
| **Kanallar** | kanal satırları (`ChannelsTab.kt:226`) | kanalın video ızgarası (`ChannelVideosRoute`, `ChannelsTab.kt:341`; `ChannelContent.kt:375`) | **evet** — en çok kazanan | **~900 dp** | Detay bir *ızgara*; tek sütuna düşerse çift panel tek panelden kötü. Panel 240 dp + iki sütun 544 dp + oluk ≈ 800 dp içerik ⇒ pencere ~900 dp (ray dahil) |
| **Listeler** | liste satırları (`PlaylistsTab.kt:132`) | `PlaylistDetailRoute` video **satırları** (`PlaylistDetailRoute.kt:157`) | **evet** | **840 dp** | Detay satır listesi, 490 dp'de rahat; ızgara şartı yok |
| **Geçmiş** | izleme satırları (`HistoryTab.kt:152`) | — (detay yok, satır→oynatıcı) | **hayır** | — | Liste→detay ilişkisi yok; çift panel uydurma olur |
| **İzle** | — | video ızgarası (`EytbRoot.kt:926`) | **hayır** (panel), ama **sütun** artar | ≥900 dp'de 4. sütun | Panel bölmek akışı 2 sütuna düşürür |
| **Ebeveyn** | bölüm listesi (bütçe/pencere/kanal/profil kartları) | seçili bölümün formu | **hayır (v1)** | — | Bugün bölümler tek `Column`; bölüm-durum makinesi yok. Geniş ekranda doğru cevap çift panel değil, **maks. genişlik** (§T5) |

`Geçmiş` neden otomatik olarak eleniyor: satıra dokunma `Screen.Player`'a gidiyor (`EytbRoot.kt:388-391`), yani "detay" tam ekran oynatıcı. Çift panelin sağ yarısında oynatıcı açmak oynatıcıyı küçültmek demek — ürün kararı olarak reddedildi (tek oynatma yolu: tam ekran).

## 2.4 `androidx.window` / `WindowSizeClass` / `material3-adaptive` — bağımlılık maliyeti

Bugün hiçbiri yok; 600 ve 840 sabit olarak gömülü (`EytbPaneScaffold.kt:32`, `FeedGridLayout.kt:53`). Ölçtüğüm gerçekler:

| Artefakt | Durum | Maliyet |
|---|---|---|
| `androidx.compose.material3.adaptive:adaptive` + `adaptive-layout` | **BOM 2025.10.01 içinde** (BOM POM'unda `androidx.compose.material3.adaptive` girdileri var) — sürüm koordinasyonu yok, tek satır bağımlılık | Orta: `PaneScaffoldDirective`, `ListDetailPaneScaffold`, `currentWindowAdaptiveInfo()` gelir |
| `androidx.compose.material3:material3-window-size-class` | BOM içinde; **ama `@ExperimentalMaterial3WindowSizeClassApi`** ve `calculateWindowSizeClass(activity)` Activity ister | Düşük; Compose-only ölçümle çakışır |
| `androidx.window:window` / `window-core` | **BOM'da yok**, ayrı hat: son sürüm `1.6.0-alpha05` (Google Maven metadata; kararlı hat 1.5.x) | Yüksek: yeni sürüm hattı, alpha, `FoldingFeature` için de bu gerekir |
| Flow'un `FlowPaneScaffold.kt` (52 satır, GPL-3.0) | `references/flow/.../layout/FlowPaneScaffold.kt` | Kopyalanabilir ama `flowWindowDpSize()`, `WindowAdaptiveInfo`, `WindowSizeClass.BREAKPOINTS_V1/V2` ve `PaneScaffoldDirective` ister ⇒ **`window-core` şart** |

**Karar: `androidx.window` eklenmez.** Gerekçe: eytb'nin kararı **tek bir genişlik eşiği** ve paneller *farklı ekranlar* (liste ekranı / detay rotası), jenerik bir `ListDetailPaneScaffold` durumu değil. `PaneScaffoldDirective`'ın bize sağladığı tek gerçek değer `excludedBounds` (menteşe) ve onu da reddediyoruz (§2.5). Flow'un dosyası bu yüzden **kopya kaynağı olarak reddedildi**; kopyalanacak fikir tek: `shouldAutoFocusCurrentDestination = false` (`FlowPaneScaffold.kt:~45-50`) — "her gezinmede hedef panele odak istenirse odak ilk metin alanına düşüp klavyeyi açıyor". Bu, bizim `Ebeveyn` ekranımızda birebir geçerli bir tuzak; **davranış olarak** alınır, kod olarak değil.

İki paneli kendimiz yazıyoruz: **~130 satır** (seçili satır durumu + `Row` + iki `weight` + geri tuşu eşlemesi). `ListDetailPaneScaffold` alınsaydı ~40 satır tasarruf, karşılığında 3 yeni artefakt + alpha riski. Oran bizim lehimize değil.

## 2.5 Katlanabilir menteşe: **ret**

`FoldingFeature` / `WindowLayoutInfo` yalnız `androidx.window` ile gelir (§2.4). Kazanç ne olurdu:

- **Kitap postürü, dikey menteşe:** çift panel açıkken menteşe tam iki panelin arasına düşer — yani **menteşe bilgisi olmadan da doğru görünür**. Çift panelin kendisi zaten menteşeyi ikiye bölüyor; `excludedBounds` eklemek yalnız 8–16 dp'lik oluk ekler.
- **Yatay menteşe (masaüstü postürü):** oynatıcı üstte, kontroller altta = gerçek bir kazanç. Ama: (1) ürün hedefi 6–15 yaş, masada yarım katlanmış telefonla video izleme senaryosu ölçülmedi; (2) bunun için `window` + posture dinleyici + oynatıcı düzeninin iki varyantı gerekir (**~150 satır + alpha bağımlılık**).
- **Kazanç olmayan:** ızgara zaten `GridCells.Adaptive` — menteşenin üstünden geçen kart olmaz, çünkü kart genişliği sabit alt sınırla bölünüyor.

**Verdict: reddet, yeniden bakma koşulu yaz.** Koşul: çift panel (T3/T4) yayımlandıktan sonra, açılmış kitap postürlü bir cihazda (ör. Pixel Fold sınıfı, iç ekran ~840 dp) menteşe **bir panelin içine** düşüyorsa — o zaman `excludedBounds` için `window` eklenir. Ondan önce eklemek, tek bir olası senaryo için alpha sürüm hattı getirmek olur.

## 2.6 Tablet için kopya kaynakları

| Kaynak | Lisans | Satır | Karar |
|---|---|---|---|
| `references/flow/.../layout/FlowPaneScaffold.kt` | GPL-3.0 | 52 (`wc -l`) | **reddet** — `window-core`/`window` ister; tek kopyalanabilir fikir `shouldAutoFocusCurrentDestination = false`, davranış olarak alınır (§2.4) |
| `references/flow/.../shared/FlowDpadFocus.kt` | GPL-3.0 | 207 | tablette **gerekmez** (`LocalDpadNavigation = false` iken tüm modifier'lar `this` döner). TV için bkz. §3.9 |
| `references/flow/.../shared/card/VideoCardStacked.kt` | GPL-3.0 | 240 | zaten kopyalandı (`app/.../VideoCardStacked.kt`); geniş ekran uyarlaması **bize ait** |
| AndroidX `ListDetailPaneScaffold` | Apache-2.0 | — | **reddet** (§2.4) |
| Çift panel kodu | — | **bize ait, ~130** | kopyalanacak GPL kaynak **yok**; Flow'da liste-detay paneli bulunmuyor (`EytbPaneScaffold.kt:6-7` aynı şeyi söylüyor) |

---

# Bölüm 2 — Android TV

## 3.1 İstemci karşılaştırması

| İstemci | Kaynak durumu | Gezinme modeli | Ana ekran | Odak | Uzaktan kumanda metin girişi |
|---|---|---|---|---|---|
| **SmartTube** `yuliskov/SmartTube`, GPL-3.0 | **birincil-web** — GitHub raw manifest + `BrowseFragment.java` indirildi; dosya adları doğrulandı | **Sol çekmece** (Leanback `HeadersSupportFragment`, `HEADERS_ENABLED`) | Satır tabanlı (`MultipleRowsFragment`) | Leanback `ImageCardView` + `FocusHighlight`; bizim kopyamız yok | Arama: `SearchTagsFragment` (system IME + etiket geçmişi); giriş: **`AddDeviceActivity`** (telefonla eşleştirme, DIAL) + `SignInActivity` (kod) |
| **LibreTube** (yerel klon, GPL-3.0) | **yerel** `references/libretube` | **TV UI'ı yok**: `androidx.tv`/`leanback` bağımlılığı **sıfır** (`gradle/libs.versions.toml` + `app/build.gradle.kts` grep: eşleşme yok), TV'ye özel kaynak dizini yok | telefon düzeni | yok (`focusRequester`/`onKeyEvent` grep: eşleşme yok) | — |
| **LibreTube manifest** | **yerel** `AndroidManifest.xml:6-11,25` + `LEANBACK_LAUNCHER` kategorileri | kurulabilir + başlatılabilir | — | — | — |
| **NewPipe** (yerel klon, GPL-3.0) | **yerel** `references/newpipe/app/src/main/AndroidManifest.xml:25,28` — `touchscreen`/`leanback` `uses-feature` var | TV UI'ı yok | telefon | — | — |
| **"NewPipe TV" fork'u** | **aranamadı → yok sayılır.** GitHub araması (`newpipe tv in:name`) en üst iki sonuç **0 yıldız** (`michalkormanak-ctrl/NewPipeTV`, `Alz127/Newpipe-smart-tv`) — bakımsız/doğrulanamaz | — | — | — | — |
| **"LibreTube TV" fork'u** | **yok** (`libretube tv in:name` araması sonuç döndürmedi) | — | — | — | — |
| **Flow** (yerel klon, GPL-3.0) | **yerel** — 30 dosya `LocalDpadNavigation` kullanıyor; tam D-pad katmanı var | sekme/rail | ızgara + raf | `focusLift` 1.05 / 1.1, `dpadFocusGroup`, `DpadReturnFocus` | `FlowSearchField.kt` D-pad dalı |
| **Compose for TV** `androidx.tv:tv-material` Apache-2.0 | **birincil-web** — AAR indirildi, sınıf listesi okundu | `NavigationDrawer` + `NavigationDrawerItem` | — | `Surface` + `Glow`/`SurfaceGlow`/`SurfaceScale` | — |

Kritik negatif sonuç: **TV için hazır, kopyalanabilir GPL-3.0 Compose UI'ı yok.** Ne NewPipe'ın ne LibreTube'ün TV varyantı var; SmartTube'un TV UI'ı var ama **Java + AndroidX Leanback** — Compose uygulamasına kopyalanamaz. Elimizdeki tek gerçek kopya kaynağı **Flow'un D-pad katmanı** (GPL-3.0, aynı yazar hattı, Compose, zaten kopyaladığımız repo).

## 3.2 SmartTube ne yapıyor (birincil-web, dosya adları doğrulandı)

Manifest (`smarttubetv/src/main/AndroidManifest.xml`, indirildi):

- `android.hardware.touchscreen` `required="false"` (satır 41), `android.software.leanback` **`required="true"`** (satır 44) → SmartTube **yalnız TV'ye kurulur**. Bizim tek APK'mız `required="false"` olmak zorunda.
- `android:banner="@mipmap/app_banner"` (satır 56); `LEANBACK_LAUNCHER` kategorisi (satır 93); tema `App.Theme.Leanback.Browse`.
- `screenOrientation="unspecified"` her aktivitede; `configChanges` içinde **`density` yok** (bizim `AndroidManifest.xml:38`'de var).

UI modeli:

| Dosya | Satır (≈) | Ne yapıyor |
|---|---|---|
| `tv/ui/browse/BrowseFragment.java` | 456 | `setHeadersState(HEADERS_ENABLED)` (188), `setHeadersTransitionOnBackEnabled(true)` (189), `ArrayObjectAdapter(ListRowPresenter())` (179-180) → **sol çekmece + satır listesi** |
| `tv/ui/mod/leanback/headers/ExtendedHeadersSupportFragment.java` | 112 | Çekmece başlıkları (ikon + uzun basma) |
| `tv/ui/browse/video/MultipleRowsFragment.java` | 379 | Ana ekran: birden çok yatay raf |
| `tv/ui/browse/video/VideoRowsFragment.java` | 25 | Tek bölümün rafı |
| `tv/ui/browse/SectionHeaderItem.java` | 19 | Bölüm başlığı modeli |
| `tv/ui/widgets/complexcardview/ComplexImageCardView.java` | 150 | Kart + ilerleme + süre; Leanback `ImageCardView` üstüne |
| `tv/ui/widgets/browse/NavigateTitleView.java` | 423 | Başlıkta ok/geri gezinme |
| `tv/ui/browse/settings/SettingsGridFragment.java` | 160 | **Ayarlar = ızgara kart**, satır içi metin alanı yok |
| `tv/ui/search/tags/SearchTagsFragment.java` | 397 | Arama: system IME + etiket geçmişi |
| `tv/ui/common/LeanbackActivity.java` | 126 | Leanback tabanı |
| `tv/ui/common/keyhandler/DoubleBackManager.java` | — | Çift geri = çıkış onayı |
| `tv/ui/playback/PlaybackFragment.java` | 1469 | Oynatıcı: Leanback `PlaybackTransportControlGlue` + `actions/*Action.java` (kalite, hız, altyazı, ses) |
| `tv/ui/adddevice/AddDeviceActivity.java` + `signin/SignInActivity.java` | — | **Telefonla eşleştirme / kodla giriş** — TV'de yazmadan hesap |

Dersler (bize taşınacak **davranış**, kod değil):

1. **Sol çekmece**, üst sekme değil — 5 hedefimiz çekmecede ikon+etiket olarak 10-foot okunur.
2. **Satır tabanlı ana ekran**; ızgara değil. Bizim feed'imiz tek ızgara; TV'de satırlara bölmek ürün değişikliği — **v1'de ızgara kalır**, sütun artar (§3.6).
3. **Ayarlar = ızgara kart**, form değil. `Ebeveyn` ekranımız form; TV'de bölüm kartlarına ayrışmalı (§3.8).
4. **Metin girişi TV'de minimum**: SmartTube arama için IME'ye razı, hesap için **telefon eşleştirme** kullanıyor. Bizim karşılığımız: kanal ekleme = dosyadan içe aktarma (ticket 15 zaten var) veya yerel indeksten D-pad seçim; **URL yazdırmak yok**.
5. **Çift geri = çıkış onayı** (`DoubleBackManager`) — tek geri basışı uygulamayı kapatmasın.

## 3.3 LibreTube / NewPipe — neden kaynak değiller

| Kanıt | Sonuç |
|---|---|
| `references/libretube/app/src/main/AndroidManifest.xml:6-11` — `leanback`/`touchscreen` `required="false"` | TV'ye **kurulur** |
| `references/libretube/.../AndroidManifest.xml:25` — `android:banner` | çekmecede görünür |
| `LEANBACK_LAUNCHER` kategorileri (birden çok `activity-alias`) | TV başlatıcısında **açılır** |
| `gradle/libs.versions.toml` + `app/build.gradle.kts` içinde `androidx.tv` / `leanback` bağımlılığı **yok**; kaynakta `focusRequester`/`onKeyEvent` **yok** | TV için **tasarım yok** — telefon arayüzü odakla geziliyor |

Yani "LibreTube TV" diye bir şey **yok**; olan şey "TV'ye kurulabilen LibreTube". Bu bizim için bir uyarı: manifest'i eklemek TV desteği *değildir*, sadece kurulabilirlik.

## 3.4 Compose for TV — ne var, ne **yok**

**Sürüm kararı (birincil-web, POM/AAR indirildi):**

| Sürüm | İstediği Compose | Bizim BOM | Sonuç |
|---|---|---|---|
| `androidx.tv:tv-material:1.1.0` | `ui`/`foundation` **1.10.3**, `annotation` 1.9.1 | BOM 2025.10.01 → `ui`/`foundation` **1.9.4** | **BOM bump zorunlu** → reddedildi (bu ticket'ın işi değil) |
| `androidx.tv:tv-material:1.0.1` | `ui`/`foundation` **1.6.8** | 1.9.4'e yukarı çözülür | **alınır** |
| `androidx.tv:tv-foundation:1.0.0` | — | — | yalnız `text/TvImeOptions`, `TvKeyboardAlignment` + `ExperimentalTvFoundationApi` |

`tv-material` **BOM'da yok** (BOM POM'unda `androidx.tv` girdisi yok) → sürüm elle yazılır: `androidx.tv:tv-material:1.0.1`, minimum `minSdk 23` (AAR manifest'i) — bizim 26 sorun değil.

**`TvLazyRow` / `TvLazyColumn` YOK.** İkili kanıt: (1) `tv-foundation:1.0.0` AAR'ının `classes.jar`'ında `lazy` içeren **0 sınıf**; (2) AndroidX kaynak ağacında `tv/tv-foundation/.../foundation` altında yalnız `text/` var. Kısa brief'teki "Compose for TV `TvLazyRow` veriyor" varsayımı **yanlış** — bu API 1.0'da yok. TV'de yatay/dikey listeler **normal `LazyRow`/`LazyColumn`** + `focusRestorer()`/`focusGroup()` ile yapılır (Flow'un `dpadFocusGroup()`'u tam bunu sarmalıyor, `FlowDpadFocus.kt:~170`).

**Gerçekten verdiği bileşenler** (`tv-material` kaynak ağacı, `androidx-main`): `Card`, `Carousel`, `Surface` (+`SurfaceGlow`, `SurfaceBorder`, `SurfaceScale`, `SurfaceStyles`), `NavigationDrawer` + `NavigationDrawerItem`, `ListItem`, `Tab`/`TabRow`, `Button`/`WideButton`/`IconButton`, `Checkbox`/`RadioButton`/`Switch`/`Chip`/`Slider`, `Text`, `Typography`, `ColorScheme`, `Shapes`, `MaterialTheme`, `BringIntoViewIfChildrenAreFocused`, `KeyEventPropagation`.

**Tema maliyeti (uyarı):** `androidx.tv.material3.MaterialTheme` **ayrı** bir `ColorScheme`/`Typography`/`Shapes` ister. TV ekranları M3 `MaterialTheme` ile karışmaz → `EytbTheme.kt`'nin bir TV varyantı gerekir (~90 satır), yoksa kartlar renk token'larımızı görmez.

## 3.5 Bileşen → ekran eşlemesi (tek tek)

| Bileşen | Hangi ekranda | Karar | Uyarlama listesi |
|---|---|---|---|
| `androidx.tv.material3.NavigationDrawer` + `NavigationDrawerItem` | çekmece (5 sekme) | **kopyala (kütüphane) / uyarla** | `EytbNavigationRail`'in TV eşi; `EytbTabIcon` (Canvas, `EytbChrome.kt:246-257`) yeniden kullanılır; kilit rozeti (`EytbTab.Parent`) korunur; kapalıyken 5 ikon, `Left` basışında açılır |
| `androidx.tv.material3.Card` | **reddet** | İzle ızgarası | Kartlarımız `EytbCard`+`MediaVideoCard` (16:9, 16 dp köşe). `tv Card` farklı tipografi/glow getirir; görsel kimliği bozar. Odak halkası `Surface` yerine **Flow'un `focusLift`**'i ile verilir |
| `androidx.tv.material3.Surface` | **uyarla** | tam ekran bölümler/diyaloglar (PIN, uygulama diyaloğu) | `FlowBottomSheet` yerine TV'de diyalog; `Surface`'ın odak glow'u PIN tuşlarında okunur |
| `androidx.tv.material3.Carousel` | **reddet** | İzle | Hero/öne çıkan içerik yok; parallax arka plan ürün yüzeyi değil. ~250 satır kütüphane kodu boşa |
| `androidx.tv.material3.ListItem` | **uyarla** | Kanallar, Geçmiş, Listeler satırları | Satır başlığı 18–20 sp, alt satır 16 sp; `HistoryTab`/`ChannelsTab` satırları `ListItem`'a sarılır, `MediaRow` içi korunur |
| `androidx.tv.material3.TabRow` | **uyarla** | kanal içi sekmeler (`ChannelTabRow`) | Bugünkü satır M3 `SecondaryScrollableTabRow` (`ui/flow/.../channel/ChannelTabRow.kt:43,49`) — TV'de `Left/Right` hem odağı hem kaydırmayı yürütür; `tv Tab` dokunma hedefi yerine 10-foot odak ölçüsü verir |
| `androidx.tv.material3.Text` / `Typography` | **kopyala (kütüphane)** | tüm TV ekranları | 10-foot ölçek: bizim `cardTitle 16 sp` / `labelSmall 11 sp` (`docs/design/v1-screens.md:211,226`) 2 m'den okunmaz |
| `BringIntoViewIfChildrenAreFocused` | **kopyalama** | — | Kütüphane içi yardımcı; TV'de normal `LazyRow`/`LazyVerticalGrid` odaklı öğeyi kendisi görünür alana kaydırır |
| `KeyEventPropagation` / `KeyEventUtils` | **kopyalama** | — | Flow'un `onMenuKey`/`dpadVerticalFocusExit`'i aynı işi yapıyor (§3.9); iki sistem karıştırılmaz |
| `Carousel`, `ImmersiveList`, `tv Icon` | **reddet** | — | Kullanılmayan yüzey; APK ve zihinsel yük |

**Kapalı lisanslı hiçbir şey önerilmedi.** `media3-cast` (kapalı, AGENTS.md yasağı) ve SmartTube'un kendi koduna (GPL ama Java/Leanback) dokunulmuyor.

## 3.6 Beş sekme, TV'de ne olur + odak sırası

Ortak çerçeve: `EytbScreenScaffold` üç varyant kazanır — `BottomBar` (W<600), `Rail` (W≥600), `Drawer` (TV). Karar `usesNavigationRail()`'in yanına `usesTvDrawer()` olarak girer; TV bayrağı **iki kaynaktan**: `LocalDpadNavigation` (Flow'dan kopya) ve manifest'teki leanback özelliği.

| Sekme | TV'de | Odak sırası (soldan sağa / yukarıdan aşağı) |
|---|---|---|
| **İzle** | ızgara, **4 sütun** (960 dp TV'de 240 dp kart); üstte `ContinueWatchingShelf` (`ContinueWatchingShelf.kt`) yatay raf olarak | İlk odak: rafın ilk kartı; yoksa ızgaranın ilk kartı → sağa doğru satır → aşağı satır. `Up` en üstte → arama hapı (`EytbSearchEntry`) → `Up` → profil çipi |
| **Kanallar** | `LazyColumn` satırları (`ListItem` ölçüsü) | İlk odak: ilk kanal satırı; `Center` → kanalın video ızgarası (tam ekran rota, geri = listeye + odak aynı satıra `dpadReturnFocus`) |
| **Geçmiş** | `LazyColumn` satırları; silme **yalnız** `Menu` tuşu → PIN kapısı → sil | İlk odak: en son izlenen satır (liste zaten yeniden→eskiye, `HistoryTab.kt:152`) |
| **Listeler** | `LazyColumn` satırları; satır ⋮'si `skipDpadFocus`; `Menu` = ⋮ menüsü | İlk odak: ilk liste; `Center` = detay |
| **Ebeveyn** | `PinGateScreen` → bölüm kartlarından oluşan **dikey ızgara** (bütçe / pencere / kanallar / profiller / geçmiş) — SmartTube `SettingsGridFragment` modeli | İlk odak: "1" tuşu (PIN) → 6 hane → otomatik doğrula → bölüm ızgarasının ilk kartı → `Center` = bölüm formu (tek panel) |

Odak sırasının **yazılı** olması şart: Compose'un varsayılan odak araması **geometriktir** (merkeze en yakın), bu yüzden tam genişlik bir raf başlığı, altındaki kartlarla hizalanmadığı için `Down`'da atlanır — Flow bunu `dpadShelfRow` ile çözüyor (`FlowDpadFocus.kt`, "the D-pad picks the nearest item by centre" notu). Bizim `EytbSectionTitle` + ızgara ikilimizde aynı tuzak var.

## 3.7 Zorunlular — bugünkü durum

| Zorunlu | Bugün | Yapılacak | Kanıt |
|---|---|---|---|
| `LEANBACK_LAUNCHER` intent filtresi | **yok** — manifest'te yalnız `LAUNCHER` | `MainActivity`'e ikinci `<category>` | `app/src/main/AndroidManifest.xml:41-44` |
| `android.software.leanback` `required="false"` | **yok** | ekle (tek APK, telefon+TV) | SmartTube `required="true"` (yalnız TV) — bize uymaz |
| `android.hardware.touchscreen` `required="false"` | **yok** | ekle; yoksa Play/Launcher telefon özelliği ister | `references/libretube/...:9-11` örneği |
| `android:banner` (320×180) | **yok** (`fastlane`/`metadata` var, banner yok) | yeni görsel varlık + manifest | SmartTube `@mipmap/app_banner` (satır 56) |
| Overscan güvenli alanı | **yok** — `systemBarsPadding()` TV'de 0 dp padler | TV'de 48 dp / 27 dp sabit pad (960×540 dp'nin %5'i) | `EytbChrome.kt:455` |
| D-pad odak sırası | bugün yalnız Compose'un geometrik varsayılanı | `dpadShelfRow`, `dpadDownTo`, `dpadFocusGroup`, `dpadReturnFocus` | §3.9 |
| Odak görünürlüğü (2 m) | `clickable` varsayılan ripple; ölçek **yok** | `focusLift` `CARD_SCALE = 1.05` / `SMALL_SCALE = 1.1` | `FlowDpadFocus.kt:47-52` (`FocusLiftDefaults`) |
| 10-foot tipografi | kart 16 sp, etiket 11 sp | `tv Tyography` + **min 16 sp** kuralı | `docs/design/v1-screens.md:211,226` |
| Dokunma-only hiçbir şey | geçmiş silme **uzun basma** (`HistoryTab.kt:253`); liste satırı ⋮; oynatıcı jest katmanı | `Menu` tuşu eşlemesi (`onMenuKey`); jest katmanı TV'de kapalı | `FlowDpadFocus.kt` `onMenuKey` |
| PIN (uzaktan kumanda) | **hazır**: 3×4 `OutlinedButton` ızgarası (`PinScreens.kt:446-478`) + gizli `BasicTextField` (`PinScreens.kt:424-444`) — ikisi de mevcut | TV'de **`PinField` gizlenir**, `PinPad`'e `focusGroup` + ilk odak "1" + 6 hanede otomatik doğrulama | §3.8 |
| Arka plan oynatma kapalı | TV'de de aynı (`ProcessLifecycleOwner.onStop` → `ACTION_STOP`) | değişiklik yok — TV'de "arka plan" yok | AGENTS.md |

## 3.8 İki somut risk

### (a) Oynatıcı jest katmanı TV'de anlamsız

- `PlayerView(useController = false)` (`EytbPlayerScreen.kt:923-925`) → **tüm** kontroller bizim Compose kontrol katmanımızda (`PlayerTransportControls.kt:82`). Media3'ün kendi D-pad'li kontrol çubuğu **devre dışı**, yani hazır D-pad desteği **yok**.
- `pointerInput` + `SeekTapAccumulator` (`EytbPlayerScreen.kt:999-1013`), çift dokunma bölgeleri (`PlayerSeekTapZone.kt`), sürükleme (`PlayerDragGestures.kt`) → uzaktan kumandada hiçbiri tetiklenmez. Zarar vermezler ama **hiçbir şey de yapmazlar**; TV'de kapatılmalı (`LocalDpadNavigation` iken `pointerInput` eklenmez) ki odak trafiği jest katmanıyla çakışmasın.
- Tuş eşlemesi (yeni, ~180 satır): `CENTER` = oynat/duraklat + kontrolleri göster; `LEFT/RIGHT` = ±10 s (kontroller görünürken), `DOWN` = alt çubuk (kalite/altyazı/hız), `MENU` = altyazı menüsü, `BACK` = kontroller görünürken gizle, değilse çık.
- Kontrol otomatik gizlenme: tek sabit `ControlsAutoHideMs = 3000` (`EytbTheme.kt:90`). TV'de D-pad için **7000 ms** olmalı — bu ölçü repo araştırmasında zaten var (`docs/research/yt-clients-ui.md:97`: NewPipe 2000 ms dokunma / 7000 ms d-pad). Yani sabit ikiye ayrılır.

### (b) Ebeveyn ekranı metin alanları

`ParentScreen.kt`'de **8** `OutlinedTextField` var (255, 280, 458, 751, 801, 808, 1042). TV'de her biri system IME açar; 2 m'den D-pad ile harf seçmek işkence, çocuk için değil **veli** için bile.

TV karşılıkları (hepsi metin alanı yerine odak durağı):

| Alan | Bugün | TV'de |
|---|---|---|
| Günlük süre (dakika) | serbest sayı alanı (`:751`) | **stepper**: −15 / −5 / +5 / +15 düğmeleri, değer `titleLarge` ortada |
| İzleme penceresi başlangıç/bitiş | iki metin alanı (`:801,808`) | **iki tekerlek seçici**: saat 0–23, dakika yalnız `:00 :15 :30 :45` (4 seçenek) → toplam 28 odak durağı, `Up/Down` ile |
| Kanal ekleme | URL/arama alanı | **dosyadan içe aktarma** (ticket 15 zaten var: NewPipe JSON + düz metin) veya **yerel indeksten D-pad seçim** (`:index-room` FTS); serbest URL yazma TV'de sunulmaz |
| Profil adı | metin alanı (`:458`) | ön tanımlı adlar + "1/2/3" (çocuk adı yazmak zorunlu değil) |
| PIN | `PinField` + `PinPad` | yalnız `PinPad` (§3.7) |

Bu, SmartTube'un `SettingsGridFragment` (ayar = ızgara kart, form değil) ve `AddDeviceActivity` (yazmadan eşleştirme) dersinin bizdeki karşılığı. **Sunucu bileşeni olmadığı için** "telefonla eşleştirme" (SmartTube'un DIAL/kod yolu) bizde mümkün değil — en yakın meşru yol dosya içe aktarma, çünkü ticket 15 zaten var ve dosya seçici metin gerektirmiyor.

## 3.9 Kopyalanabilir satır toplamı

| Kopya kaynağı | Lisans | Satır | Karar | Hedef |
|---|---|---|---|---|
| `references/flow/.../shared/FlowDpadFocus.kt` | GPL-3.0 | **207** (`wc -l`) | **kopyala** | `app/src/main/kotlin/dev/eytb/ui/flow/ui/components/shared/FlowDpadFocus.kt` |
| `references/flow/.../shared/DpadReadThrough.kt` | GPL-3.0 | **98** | **kopyala** | aynı paket |
| `references/flow/.../settings/SettingsDpadFocus.kt` | GPL-3.0 | **32** | **kopyala** (`dpadFocusStop`) | `Ebeveyn` metin blokları odak durağı olsun (yoksa D-pad ilk bloktan öteye kaydıramaz) |
| `references/flow/.../shared/FlowSearchField.kt` D-pad dalı | GPL-3.0 | ~40 (318'in içinden) | **uyarla** | ticket 26'da bu dal **bilerek çıkarılmıştı** (`docs/ATTRIBUTION.md:333`); TV ile geri gelir |
| `references/flow/.../shared/card/VideoCardStacked.kt` | GPL-3.0 | 240 (zaten kopya) | **uyarla** | `focusLift` + `skipDpadFocus` bağlanır |
| SmartTube (`BrowseFragment`, `MultipleRowsFragment`, `ExtendedHeadersSupportFragment`, `SettingsGridFragment`, `ComplexImageCardView`, `SearchTagsFragment`, `GridFragmentHelper`, `LeanbackActivity`, `PlaybackFragment`) | GPL-3.0 | ~3 260 (≈, GitHub ağaç bayt/38) | **kopyalanmaz** | Java + Leanback View; davranış referansı olarak okundu |
| LibreTube / NewPipe TV | GPL-3.0 | **0** | **kopyalanmaz** | TV kodu yok (§3.3) |
| `androidx.tv:tv-material:1.0.1` (Card, Surface, NavigationDrawer, ListItem, Tab, Typography…) | Apache-2.0 | kütüphane | **bağımlılık** (kopya değil, atıf) | `gradle/libs.versions.toml` + `NOTICE` |

**Toplam: kopyalanabilir GPL-3.0 = 337 satır** (Flow D-pad üçlüsü: 207+98+32), artı ~40 satırlık `FlowSearchField` D-pad dalı = **≈377 satır kopya**.
**Bize ait (tahmini): ≈1 035 satır** — çekmece varyantı 180, çift panel 130, geniş form sınırı 60, TV tema/overscan/ölçek 90, PIN odak 40, ebeveyn stepper/seçici 280, oynatıcı D-pad 180, debug op 70, manifest/banner ~5 + görsel.

---

# Bölüm 3 — Cihaz test protokolü (bu telefon)

> **Bu protokol çalıştırılmadı.** Yazıldı, uygulanacak. Kural: **sistem ayarları değiştirilmez** — parlaklık, döndürme, ağ, pil, **uçak modu yok**. `wm size`/`wm density` bir *görüntü* ayarıdır, geçicidir ve **aynı oturumda geri alınmak zorundadır**; unutulursa cihazın tamamı (Termux dahil) yanlış çözünürlükte kalır.

## A. Önce kaydet (zorunlu ilk adım)

```bash
adb shell wm size            # ör. "Physical size: 1080x2400"
adb shell wm density         # ör. "Physical density: 420"
adb shell dumpsys display | grep -iE "mBaseDisplayInfo|Density" | head -3
```

Bu iki değeri not et. Aşağıdaki komutların hepsi bu değerlerin **üzerine geçici** yazar.

## B. Tablette genişlik sınıflarını zorla

```bash
# 1) 590 dp — eşiğin hemen ALTI: alt çubuk, 1 sütun
adb shell wm size 1180x1920 && adb shell wm density 320

# 2) 600 dp — eşiğin TAM ÜSTÜ: ray AÇIK olmalı
adb shell wm size 1200x1920 && adb shell wm density 320

# 3) 680 dp — rayın ilk kez 2 sütun kazandırdığı yer
adb shell wm size 1360x1920 && adb shell wm density 320

# 4) ~932 dp — 3 sütun tavanı (24 dp marj + 272 dp hücre)
adb shell wm size 1864x1920 && adb shell wm density 320

# 5) 1280x800 dp — "large": form/okuma ölçüsü kırılması
adb shell wm size 2560x1600 && adb shell wm density 320

# 6) TV dp uzayı (1080p TV ≈ 960x540 dp) — burada SADECE düzen
adb shell wm size 1920x1080 && adb shell wm density 320
```

Her adımda dp genişliği = `px / (density/160)`. 320 dpi → 1 dp = 2 px.

## C. Her genişlikte bakılacaklar

| Kontrol | Beklenen | Bugün (ölçülmüş kırılma) |
|---|---|---|
| Gezinme biçimi | <600 alt çubuk; ≥600 ray | doğru (`EytbPaneScaffold.kt:41`) |
| Sütun sayısı | 590→1, 600→**1 (!)**, 680→2, ~932→3 | **600'de 1 sütun** — ray 80 dp aldı, karşılık vermedi (§2.2) |
| Kenar boşluğu | 600 dp'de 16 dp | **0 dp** (compact marj) |
| Ray ile içerik arası | nefes payı | yok: ray içeriğe yapışık |
| `Ebeveyn` formu | okunabilir ölçü (≤720 dp) | 1200 dp'ye yayılıyor |
| `Geçmiş` satırı | başlık + eylemler yakın | ekranın iki ucu |
| Oynatıcı döndürme | oynatma sürer | `configChanges` sayesinde sürer (`AndroidManifest.xml:38`) |

**Dikkat:** etkinlikte `configChanges` içinde `density|screenSize` var (`AndroidManifest.xml:38`) → `wm` değişimi aktiviteyi **yeniden kurmaz**, Compose canlı yeniden ölçer. Bu, canlı yeniden düzeni test etmek için iyi; **soğuk açılış** davranışını test etmek için uygulamayı bir kez elle yeniden başlat (başlatıcıdan **dokunarak**; `am start` döngüsü AGENTS.md'de yasak).

## D. Toplama (kanıt) ve geri alma

```bash
# ölçüm: tap değil, debug köprüsü
adb shell am broadcast -a dev.eytb.DEBUG --es op dump
adb shell cat /data/data/dev.eytb/files/debug/state.json

# geri al — HER test oturumunun SON satırı
adb shell wm size reset
adb shell wm density reset
adb shell wm size        # yalnız "Physical size: ..." yazmalı
adb shell wm density     # yalnız "Physical density: ..." yazmalı
```

Ekran görüntüsü yalnız "nasıl görünüyor" için: `adb exec-out screencap -p > proof/tablet-600dp.png`.

## E. TV davranışı bu telefonda nasıl test edilir

**Gerçek TV simüle edilemez:** `uiMode` TV biti cihaz/emülatör kaynaklıdır; bu telefonda yok. Emülatör de yok: `abiFilters` yalnız `arm64-v8a`, `armeabi-v7a` (`app/build.gradle.kts:29-31`).

Bu yüzden TV testi **üç katman**:

1. **D-pad katmanı (bu telefonda, USB/BT klavye ile veya komutla):**
   ```bash
   adb shell input keyevent KEYCODE_DPAD_DOWN    # 20
   adb shell input keyevent KEYCODE_DPAD_UP      # 19
   adb shell input keyevent KEYCODE_DPAD_LEFT    # 21
   adb shell input keyevent KEYCODE_DPAD_RIGHT   # 22
   adb shell input keyevent KEYCODE_DPAD_CENTER  # 23
   adb shell input keyevent KEYCODE_MENU         # 82 (uzun basma eşdeğeri)
   adb shell input keyevent KEYCODE_BACK         # 4
   ```
   Bunun işe yaraması için **TV modunun uygulama içinden zorlanabilmesi** gerekir (aşağıdaki ticket): `op tv on` → `LocalDpadNavigation = true` + TV çerçevesi. Bu, `op offline on|off` deseninin aynısı (`AGENTS.md` "Cihaz ayarları").
2. **Genişlik katmanı:** B'deki adım 6 (`1920x1080 @ 320` = 960×540 dp) TV'nin *dp uzayını* verir; odak halkası, sütun sayısı, overscan pad'i burada ölçülür.
3. **Gerçek cihaz katmanı (insan işi):** GitHub Releases APK'sını TV'ye kur, bir kez aç, `MENU`/`BACK`/DPAD ile 5 sekmeyi + PIN + bütçe değişimini yap. Kanıt: ekran görüntüsü + `state.json` (adb over network) — bu adım ajanın cihazı değil.

## F. Geri alma taahhüdü

- `wm size`/`wm density` **her oturum sonunda** `reset`.
- Döndürme testi gerekirse `user_rotation` **istisnadır** ve **eski değerine geri alınır** (AGENTS.md).
- Uçak modu **hiç açılmaz**; çevrimdışı davranış `op offline on|off` ile test edilir.

---

# Bölüm 4 — Ticket önerileri

Toplam **10 ticket**. Her biri kanıtla kapanacak şekilde yazıldı (cihaz çıktısı / test adı / satır sayısı).

### T1 — Chrome üç varyantlı: alt çubuk / ray / TV çekmecesi
**AC:** `usesNavigationRail()` yanında `usesTvDrawer()`; TV'de `androidx.tv.material3.NavigationDrawer` açılır, 5 hedef + `Ebeveyn` kilit rozeti görünür. Telefon/tablet düzeni **değişmez** (`EytbChrome.kt` iki yol da çizilir, tek `content()` çağrı yeri korunur). `wm size` 590/600 ile iki düzen de kanıtlanır. Çekmece 180 satır + `FlowDpadFocus` kopyası (§3.9).

### T2 — Rayın ölçtüğü genişlik: 600 dp'de 1 sütun hatası
**AC:** `600 dp` pencerede ızgara **2 sütun** ve 16 dp marj gösterir. Karar ya içerik genişliğine 600-80 uygulanır ya da ızgaraya **pencere** genişliği verilir; iki eşik tek kaynaktan (`WidthClassMediumLowerBound`) okunur. Test: `feedGridLayoutFor(600.dp)` JVM testi (`:app` testi) + cihazda 1180/1200 px @320. Kayıt: `EytbPaneScaffold.kt:32` ve `FeedGridLayout.kt:135` arasındaki ikili ölçüm.

### T3 — Kanallar çift panel (≥900 dp)
**AC:** ≥900 dp'de solda kanal listesi (240 dp), sağda kanalın video ızgarası; detay paneli ≥2 sütun. `<900` dp bugünkü tek panel. `Screen.ChannelVideos` durumu iki panelde de korunur; geri tuşu detaydan listeye döner ve **listenin kaydırma konumu** korunur. ~130 satır (bize ait).

### T4 — Listeler çift panel (≥840 dp)
**AC:** ≥840 dp'de liste + `PlaylistDetailRoute` yan yana; satır silme her iki panelde de çalışır; `Screen.PlaylistDetail` rotası iki panelde de `rememberSaveable` ile geri yüklenir (`ScreenSaver.kt`). `<840` dp değişmez.

### T5 — Geniş ekranda okuma ölçüsü (Ebeveyn, Geçmiş, Listeler)
**AC:** >840 dp'de içerik **maks. 720 dp** ortalanır (`EytbCard` `fillMaxWidth` yerine `widthIn(max)`), form alanları 720 dp'yi geçmez. 1280 dp'de ölçülür: `Ebeveyn` kartı ≤720 dp; `Geçmiş` satırı ≤720 dp. 60 satır.

### T6 — TV manifesti + banner + TV modu anahtarı
**AC:** `aapt2 dump badging` çıktısında `leanback` launcher kategorisi, `uses-feature leanback required=false`, `uses-feature touchscreen required=false`, `application-label` + `banner` görünür; **APK telefona kurulmaya devam eder** (`adb install -r -t`). Yeni debug op: `op tv on|off` → `LocalDpadNavigation` + TV çerçevesi; `state.json`'a `tvMode` yazar. Banner 320×180 varlığı eklenir.

### T7 — Flow D-pad katmanını kopyala (337 satır)
**AC:** `FlowDpadFocus.kt` (207), `DpadReadThrough.kt` (98), `SettingsDpadFocus.kt` (32) `app/.../ui/flow/ui/components/shared/` altına kopyalanır (kaynak+lisans başlığı, Flow commit `1ee128f`); `docs/ATTRIBUTION.md`'ye **üç satır**. `LocalDpadNavigation = false` iken hiçbir görsel değişiklik yok (telefon regresyon testi: mevcut ekran görüntüleri). `op tv on` + `input keyevent` ile: odaklı kart 1.05 ölçek, `MENU` satır menüsü açar, oynatıcıdan dönüşte aynı kart odaklanır (`dpadReturnFocus`).

### T8 — İzle ızgarası ve raf TV'de
**AC:** TV'de ızgara **4 sütun** (960 dp'de 240 dp kart, `maxAutoColumns` TV'ye bağlı), `ContinueWatchingShelf` `focusRestorer`+`focusGroup` ile tek odak grubu; `Up` raftan aramaya, `Down` ızgaraya. D-pad ile 20 kart gezinildiğinde odak hiç kaybolmaz (her adımda `state.json`'da `focusedKey`). `TvLazyRow` **kullanılmaz** (§3.4).

### T9 — Ebeveyn + PIN, yalnız uzaktan kumanda ile
**AC:** TV'de `PinField` gizlenir, `PinPad` `focusGroup` + ilk odak "1"; 6 hane girilince otomatik doğrulama. Bütçe **stepper** (−15/−5/+5/+15), pencere **28 duraklı seçici** (24 saat × 4 çeyrek), kanal ekleme **dosyadan içe aktarma** veya indeksten seçim. Kabul: yalnız `DPAD_UP/DOWN/LEFT/RIGHT/CENTER/BACK` ile PIN gir, bütçeyi 60→90 dk yap, pencereyi 18:00–20:00 yap; `state.json` üç değeri de doğrular. Metin klavyesi **hiç açılmaz** (ölçüm: `dumpsys input_method` IME görünür değil). ~320 satır.

### T10 — Oynatıcı D-pad + jest katmanının kapatılması
**AC:** `LocalDpadNavigation` iken `pointerInput` jest katmanı eklenmez; `CENTER` oynat/duraklat, `LEFT/RIGHT` ±10 s, `DOWN` alt çubuk, `MENU` altyazı, `BACK` önce kontrolleri gizler. Otomatik gizlenme D-pad'de **7000 ms**, dokunmada **3000 ms** (`EytbTheme.kt:90` ikiye ayrılır; ölçü `docs/research/yt-clients-ui.md:97`). Kabul: video oynarken sırayla CENTER/LEFT/RIGHT/DOWN/MENU/BACK gönderilir; `state.json`'da `positionMs` değişimi ±10 s ve `controlsVisible` geçişleri görülür.

**Ek (ticket değil, karar):** `.scratch/eytb-v1/spec.md:152` Android TV'yi kapsam dışı sayıyor, `docs/research/yt-clients-features.md:553` "ASLA" diyor. Ürün sahibi TV'yi istiyorsa **ADR-0011** ile bu iki satır düzeltilmeli; aksi halde T1/T6/T7/T8/T9/T10 açılmaz.

---

# Bölüm 5 — Doğrulayamadıklarım

1. **"Leaseback" / odak geri verme kuralları** — brief'te geçen bu terimi hiçbir AndroidX/kaynak dokümanda doğrulayamadım. Karşılığı olduğunu düşündüğüm gerçek mekanizmalar: `focusRestorer()` (grup odak hafızası), `FocusRequester` + `LaunchedEffect { withFrameNanos {} }` ile dönüş odağı, ve `LazyRow`/`LazyVerticalGrid`'in odaklı öğeyi görünür alana kaydırması. Bunları **kodla** doğruladım (`FlowDpadFocus.kt`); "leaseback" adını doğrulamadım, o yüzden belgede bu adı kullanmadım.
2. **`VideoCardDefaults.Inset` değeri** — ızgara aritmetiğinde kullanıldı ama nesne tanımı grep'te çıkmadı; bu yüzden 3 sütun eşiğini **aralık** olarak verdim (≈920–936 dp).
3. **`tv-material:1.0.1`'in Compose 1.9.4 ile ikili uyumu test edilmedi** — yalnız sürüm aritmetiği (1.6.8 alt sınırı, yukarı çözülür) kontrol edildi. Derleme kanıtı ticket T6'nın ilk adımı olmalı.
4. **SmartTube'un odak ölçeği sayısı** — `ImageCardView` + `FocusHighlight` kullanıyor (dosya adları doğrulandı), ama Leanback'in ölçek sabitini SmartTube kaynağında okumadım; "Leanback varsayılanı" **ikinci el**.
5. **SmartTube'un `TvLazyRow` benzeri** yok (Leanback `HorizontalGridView`), o yüzden Compose tarafında karşılaştırma yapılamadı.
6. **Gerçek TV cihazında hiçbir şey ölçülmedi** — bu belgedeki TV sayıları (48/27 dp overscan, 4 sütun, 7000 ms) ya kütüphane eşiği ya repo içi araştırma ya da hesap; cihazda doğrulanmadı.
7. **Pixel Fold sınıfı iç ekran genişliği** (menteşe kararının koşulu) — cihaz üzerinde ölçülmedi; koşul "ölçülürse yeniden bak" olarak bırakıldı.

---

# Bölüm 6 — Kaynaklar

**Yerel (okundu):** `app/.../EytbPaneScaffold.kt`, `app/.../EytbChrome.kt`, `app/.../EytbTheme.kt`, `app/.../EytbRoot.kt`, `app/.../ui/flow/ui/components/FeedGridLayout.kt`, `app/.../ChannelsTab.kt`, `PlaylistsTab.kt`, `PlaylistDetailRoute.kt`, `HistoryTab.kt`, `ParentScreen.kt`, `PinScreens.kt`, `EytbPlayerScreen.kt`, `app/src/main/AndroidManifest.xml`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `docs/design/v1-screens.md`, `docs/ATTRIBUTION.md`, `docs/research/yt-clients-ui.md`, `.scratch/eytb-v1/spec.md`, `references/flow/.../{FlowDpadFocus,DpadReadThrough,SettingsDpadFocus,FlowPaneScaffold}.kt`, `references/libretube/app/src/main/AndroidManifest.xml`, `references/newpipe/app/src/main/AndroidManifest.xml`.

**Birincil-web (indirildi):** `raw.githubusercontent.com/yuliskov/SmartTube/master/smarttubetv/src/main/{AndroidManifest.xml, java/.../browse/BrowseFragment.java}`; GitHub ağaç API'si (`yuliskov/SmartTube`, `androidx/androidx`) — dosya adları ve bayt boyutları; Google Maven: `androidx.tv:tv-material` 1.0.1/1.1.0 POM, `tv-material` AAR manifesti + `classes.jar` sınıf listesi, `tv-foundation:1.0.0` AAR `classes.jar` (lazy sınıfı **yok**), `androidx.compose:compose-bom:2025.10.01` POM, `androidx.window:window` metadata; GitHub arama API'si (`newpipe tv in:name`, `libretube tv in:name`).

**İkinci el (doğrulanmadı, dosya adı verilmedi):** M3 adaptive 600/840 liste-detay eşiği ve `ListDetailPaneScaffold` davranışı; Leanback `FocusHighlight` varsayılan ölçeği; Android TV 5% overscan geleneği.
