# İlk açılış karşılaması — nereden kopyalanır, ne kadar, neyi reddediyoruz

Research date: 2026-12-15. Author: research sub-agent. Scope: how eytb should do a first-run
welcome + short introduction that appears once, has a one-tap **Atla** for the whole thing, assumes
the first run happens **in parent mode**, and can never stand between the child and the content.
No code was written or changed; no gradle was run.

Every claim is tagged:

- `[src: path:line]` — read today in a clone under `references/` (primary).
- `[doc: URL]` — Android developer docs, fetched today through `rk fetch` (2026-12-15).
- `(inferred)` — my reading, not directly evidenced.
- `(bulunamadı)` — I looked for it and it is not there; do not build on it.

---

## TL;DR — öneri

1. **Akış 2 ekran + mevcut PIN ekranı.** Karşılama → "nasıl çalışır" (3 satır) → **mevcut**
   `FirstRunScreen` (`PinScreens.kt:59`). Yeni kurulum sihirbazı yok: kanal ekleme, içe aktarma,
   bütçe, pencere ekranları eytb'de **zaten var** (`ParentScreen.kt:388`, `:451`, `:746`, `:791`).
2. **`Atla` üst barın sağında, iki ekranda da aynı yerde, tek dokunuşta iki ekranı birden geçer** —
   ve **PIN ekranına** iner, feed'e değil. Feed yok, çünkü allowlist boş; "tanıtımı atla" ile
   "kurulumu atla" ayrı şeyler ve ikincisi mümkün değil (PIN olmadan `PinState.Ready` yok).
3. **Bayrak cihaz düzeyinde**, `ParentStore`'un mevcut `SharedPreferences` dosyasında
   (`intro_seen`). Profil düzeyinde **değil**: ilk açılışta profil yok, `profiles()` boş,
   `activeProfile()` sentetik `defaultProfile()` döndürüyor (`ParentStore.kt:96`) → profil başına
   bayrak ya yazılamaz ya da ilk gerçek profil onu gölgeler ve tanıtım **tekrar** gelir. Ayrıca
   ikinci çocuk eklemek tanıtımı yeniden oynatırdı — duvarın en kötü yeri (kurulumun ortası).
4. **Sıfırlama (ticket 45) tanıtımı geri getirir, ek kod yazmadan.** `ResetStore.PARENT`
   (`ResetPlan.kt:36`) zaten bütün `ParentStore` dosyasını siliyor ve `setup_done` da onunla
   gidiyor (`ParentStore.kt:216-221`). Yeni bir `IntroStore` açmak **9. depoyu** `AppContainer.wipeStore`
   içindeki exhaustive `when`'e ve `ResetPlanTest`'e eklemek demekti — gereksiz risk.
5. **Çocuk moduna hiç girmez, girmediği için de "duvar" olamaz.** Tanıtım yalnız
   `PinState.NeedsSetup` dalında çiziliyor (`EytbRoot.kt:263-264`); o dalda çocuk akışı,
   feed, allowlist yok. Kuralı uygulayan bir kontrol değil, dalın kendisi.
6. **Ölçü: ~41 satır Flow'dan uyarlanır, ~280 satır bizim yazmamız gerekir.** Flow'un onboarding'i
   toplam 2149 satır (`wc -l`, 14 dosya); kopyaladığımız kısım %2.

---

## 1. Mevcut istemciler ne yapıyor — dosya dosya

### 1.1 Flow (GPL-3.0, Jetpack Compose + M3) — en yakın kaynak, ama seçerek

Flow'un onboarding'i 6 adımlı **önden yüklemeli kurulum**: `WELCOME → INTERESTS → CHANNELS →
ARTISTS → ALERTS → IMPORT → READY` `[src: references/flow/app/src/main/java/io/github/aedev/flow/ui/screens/onboarding/OnboardingModels.kt:11-25]`.
Dosya boyutları (ölçüldü): `AlertsStep 138`, `ArtistsStep 103`, `ChannelsStep 147`,
`ImportSourceSheet 64`, `ImportStep 195`, `InterestsStep 101`, `OnboardingHero 179`,
`OnboardingModels 53`, `OnboardingScaffold 280`, `OnboardingScreen 166`, `OnboardingSteps 211`,
`OnboardingViewModel 253`, `ReadyStep 121`, `WelcomeStep 138` — **2149 satır**.

| Okunan yer | Ne var | Karar | Neden |
|---|---|---|---|
`OnboardingScreen.kt:59-60` | `LaunchedEffect(completed) { onComplete() }` + `BackHandler(index > 0) { back() }` | **uyarla** (2 satır) | Geri tuşu ilk adımda sisteme kalıyor; Core App Quality "her ekranda geri tahmin edilebilir olmalı" diyor `[doc: developer.android.com/docs/quality-guidelines/archive/core/core-app-quality-2026-03-20, "press the Back button … the app should navigate"]`. Aynı davranışı kopyalıyoruz, 2 ekran için yeter. |
`OnboardingScaffold.kt:59-78` | `OnboardingTopBar`: solda segmentli ilerleme, **sağda `TextButton` "Skip"** (`:76`) | **uyarla** (4 satır: düğme + 48 dp sarmalayıcı) | Konum ve tek kelime doğru. Segmentli ilerleme **reddedildi**: 2 ekran için ilerleme çubuğu gürültü; 41 satırlık `FlowSegmentedProgress.kt` bağımlılığını da getirir. |
`OnboardingScaffold.kt:74` | `if (!step.showsProgress) return@Row` — üst bar **WELCOME ve READY'de hiç çizilmiyor** | **reddet** | Tanıtımın ilk ekranında kaçış yok demek: kullanıcı yalnız birincil düğmeye mahkûm. Bizim tasarımın tam tersi. |
`OnboardingScaffold.kt:133-143` | WELCOME alt barı: solda metin düğmesi (geri yükleme), sağda ağırlıklı birincil düğme | **uyarla** (~10 satır) | Tek birincil eylem + ikincil metin düğmesi düzeni doğru. `FlowActionButton` (80 satır) ve `FlowShapeMotion.FlowPopIn` (161 satır) **kopyalanmıyor**; eytb'de M3 `Button`/`TextButton` ve `EytbTopBar` var (`EytbChrome.kt:91-95`). |
`OnboardingScreen.kt:127` | `onSkip = viewModel::next` | **reddet** | "Atla" **tek adım ilerletiyor**, tanıtımı bitirmiyor: `next()` `index + 1`e gidiyor `[src: OnboardingViewModel.kt:109-112]`. 6 adımlı akışta "Atla"ya 5 kez basmak gerekiyor. Düğmeyi kopyalıyoruz, **anlamını** değiştiriyoruz. |
`WelcomeStep.kt:114-138` | `BookendLayout`: sahne üstte, metin altta, `verticalScroll + heightIn(min = maxHeight)` — kısa pencerede üst üste binmiyor, kayıyor | **uyarla** (~9 satır) | Küçük ekran/yatay/giriş ekranı klavyesi için doğru çözüm, 9 satır. `HeroStageSize = 300.dp` ve `MaterialShapes` uyduları (`WelcomeStep.kt:44-63`, `OnboardingHero.kt` 179 satır) **reddedildi**: eytb'nin hero görseli yok ve "çocukça görsel öğe yok" kuralı (AGENTS.md) tam olarak bu tür süsleri kapsıyor. Boş sahne delik olurdu → sahne slotu da düşüyor, metin yukarıdan başlıyor. |
`OnboardingModels.kt:10-31` | `enum OnboardingStep` + `showsProgress` + `progressSteps` | **uyarla** (8 satır) | İki girdili aynı enum (`Welcome`, `HowItWorks`). `@StringRes labelRes` mekanizması **silinir**: eytb'de Türkçe metin Kotlin içinde (`PinScreens.kt:88-98`, `ParentScreen.kt:151`), `strings.xml` yalnız `app_name` taşıyor. |
`OnboardingViewModel.kt` (253) | `@HiltViewModel`, `SavedStateHandle`, `ProfileRepository`, `BackupCoordinator`, `ChannelSearch`, `FavouriteArtistPicker` | **reddet** | eytb'de DI çerçevesi, `ViewModel`, `DataStore` **yok** (grep: `app/src/main/kotlin` içinde `ViewModel|Hilt|dataStore` eşleşmesi yalnız "Flow'da var, bizde yok" yorumları). Precedent birebir aynı: `ChannelScreen.kt:22-25`, `VideoQuickActionsState.kt:48-52`. Yerine ~45 satırlık **saf** durum makinesi. |
`OnboardingViewModelTest.kt:113-123` | `back on the first step is left to the system` | **uyarla** (~8 satır, fikir) | İlk adımda `back()` `null` dönüyor; testi saf fonksiyona yazıyoruz (`decidePinState` `ParentStore.kt:742`, `ResetPlan.decide` `ResetPlan.kt:104`) çünkü ev stili bu. |
`ChannelsStep.kt` (147) · `ImportStep.kt` (195) · `ImportSourceSheet.kt` (64) | Kanal ara/seç, yedekten içe aktar | **reddet** | eytb'de ikisi de **var**: `ParentScreen.kt:388` "Kanallar", `:451` "Kanal ekle", `ImportSection.kt` (ticket 15). Kopyalamak kanal eklemenin **iki** yerini yaratır — tek kaynak ilkesini bozar. Ticket 15 yorumu bunu doğruluyor: "Yirmi kanalı tek tek eklemek onboarding'in en büyük sürtünmesiydi" `[src: ParentScreen.kt:543]` — yani sürtünme zaten çözülmüş. |
`InterestsStep.kt` (101) · `ArtistsStep.kt` (103) · `AlertsStep.kt` (138) | Öneri motoruna konu/sanatçı besleme, yeni video bildirimi | **reddet** | Flow'un bu adımları **kendi motorunu** beslemek için var. eytb'de öneri havuzu **allowlist'in kendisi** (ADR-0008), yani tohum zaten allowlist; seçilecek konu yok. |
`ReadyStep.kt` (121) | "Start watching" kitap-sonu | **reddet** | Bizde son ekran veliyi **Ebeveyn** sekmesine bırakıyor (kanal eklemek için), "izlemeye başla"ya değil. |

**Flow özeti: 2149 satırdan ~41 satır uyarlanır, ~2108 satır reddedilir.**

### 1.2 LibreTube (GPL-3.0, View/XML) — ilk açılışın *bayrak* örneği, kodun kendisi değil

- `WelcomeActivity.kt` 137 satır + `activity_welcome.xml` 181 satır + `WelcomeViewModel.kt` 83
  satır. **Reddet:** View sistemi (eytb Compose), `PreferenceHelper`, ve eytb'de karşılığı olmayan
  bir kavram — senkronizasyon sunucusu seçimi. 400 satırın bizde çalışacak kısmı ~0.
- İlk açılış tespiti: `MainActivity.kt:115` `if (!PreferenceHelper.getBoolean(WELCOME_ACTIVITY_FINISHED, false))`
  → Welcome'a yönlendir; bayrak **çıkışta** yazılıyor `[src: WelcomeActivity.kt:118]`. Bizim
  kurgumuzun aynısı; 2 satır, kopyalanacak bir şey yok, **precedent** olarak anılır.
- İlk-açılış *tahmini* bir hack: `// HACK: check if user already used app before by checking if
  they already loaded the subscriptions feed` `[src: WelcomeActivity.kt:91-92]`. **Reddet:**
  türetilmiş bir yan etkiden "gördü mü" çıkarmak, tam olarak ticket 45'in bozduğu şey.
- Tek uyarlanabilir fikir: birincil düğme **varsayılan seçimle hemen etkin**
  `[src: WelcomeActivity.kt:95]` — çıkış, cevaplanmamış soruyla kilitlenmiyor. Kod değil, kural.

### 1.3 NewPipe (GPL-3.0, Java/View) — onboarding **yok**, ilk açılışta *soru sormama* örneği

- Onboarding/karşılama/tur ekranı **bulunamadı**: `app/src/main/java` içinde
  `onboard|welcome|tutorial|intro|whatsNew` aramasında yalnız ilk-açılış altyapısı çıktı.
- `isFirstRun` bir **tercih sürümü** anahtarından türetiliyor:
  `isFirstRun = lastUsedPrefVersion == -1` `[src: references/newpipe/app/src/main/java/org/schabi/newpipe/App.kt:90-94]`.
  **Reddet** bizim için: sürüm anahtarı göç ile "gördü"yü aynı sinyale bağlıyor; sıfırlanabilir
  açık bir bayrak istiyoruz.
- Uyarlanacak kural: ilk açılışta **hiçbir şey sorulmuyor** — güncelleme-izin diyaloğu ilk
  çalıştırmada atlanıyor: `!UpdateSettingsFragment.wasUserAskedForConsent(this) && !App.getInstance().isFirstRun()`
  `[src: MainActivity.java:197-200]`. Bizde karşılığı: tanıtım ekranları izin/bildirim/telemetri
  sormaz, yalnız anlatır ve PIN'e bırakır.

### 1.4 Bakılan ama bulunamayanlar

- Flow'da **coach-mark / spotlight / showcase türü feed üstü tur** — `(bulunamadı)`:
  `references/flow/app/src/main/java` içinde `spotlight|coachmark|coach_mark|showcaseview|tapTarget`
  araması yalnız `FlowNavTransitions.kt`e düştü (geçiş gölgesi, tur değil).
- NewPipe'ta ilk-açılış **karşılama ekranı** — `(bulunamadı)`, bkz. §1.3.

---

## 2. Kopya envanteri — satır satır

| # | Ne | Kaynak | Lisans | Kaynak satır | Uyarlanan | Karar |
|---|---|---|---|---|---|---|
1 | Geri tuşu ilk adımda sisteme kalır | `flow/.../onboarding/OnboardingScreen.kt:59-60` | GPL-3.0 | 2 | 2 | uyarla |
2 | `Atla` düğmesi üst barın sağında | `flow/.../onboarding/OnboardingScaffold.kt:76` | GPL-3.0 | 1 | 4 | uyarla (48 dp sarmalayıcı ile) |
3 | Alt bar: tek ağırlıklı birincil + ikincil metin düğmesi | `flow/.../onboarding/OnboardingScaffold.kt:133-143` | GPL-3.0 | 11 | 10 | uyarla |
4 | `BookendLayout` kaydırma garantisi | `flow/.../onboarding/WelcomeStep.kt:114-138` | GPL-3.0 | 25 | 9 | uyarla |
5 | Adım enum'u + `progressSteps` | `flow/.../onboarding/OnboardingModels.kt:10-31` | GPL-3.0 | 22 | 8 | uyarla (`labelRes` silinir) |
6 | "İlk adımda geri sisteme kalır" testi | `flow/app/src/test/.../OnboardingViewModelTest.kt:113-123` | GPL-3.0 | 11 | 8 | uyarla |
7 | Üst bar (başlık + `actions` slotu) | `app/.../EytbChrome.kt:91-95` | bizim | — | 0 | zaten var, yeniden kullan |
8 | `EytbCard` / `EytbSectionTitle` / `EytbScreenScaffold` | `app/.../EytbChrome.kt:425,475,492` | bizim | — | 0 | zaten var |
9 | PIN kurulum ekranı | `app/.../PinScreens.kt:59-173` | bizim | — | 0 | **değişmez**, akışın sonu |

**Toplam: Flow'dan ~41 satır uyarlanır. Bizim yazacağımız ~280 satır** (≈45 saf durum makinesi +
≈55 karşılama ekranı + ≈75 "nasıl çalışır" ekranı + ≈18 `ParentStore` bayrağı + ≈14 `EytbRoot`
bağlantısı + ≈18 Ebeveyn satırı + ≈55 test).

### ATTRIBUTION.md'ye yazılacaklar

- `docs/ATTRIBUTION.md:52`'deki **"Yeniden kullanım politikası — kopyala, uyarla, atıf ver"**
  tablosuna bir satır: `| ui/flow/ui/screens/intro/IntroChrome.kt | ui/screens/onboarding/OnboardingScaffold.kt (59-78, 133-143) | 14 |`
  ve `| ui/flow/ui/screens/intro/IntroBookend.kt | ui/screens/onboarding/WelcomeStep.kt (114-138) | 9 |`.
- `docs/ATTRIBUTION.md:46` **"Sıfırdan yazılanlar"** bölümüne gerekçeli satır: durum makinesi
  sıfırdan, çünkü `OnboardingViewModel.kt` Hilt + `SavedStateHandle` + `ProfileRepository` taşıyor
  ve eytb'de DI/ViewModel yok (aynı gerekçe `ChannelScreen.kt:22-25`).

---

## 3. Tasarım

### 3.1 Kaç ekran, nerede

```
PinState.NeedsSetup  →  [1 Karşılama]  →  [2 Nasıl çalışır]  →  FirstRunScreen (PIN, mevcut)
                                    Atla ↘__________________________↗
```

Üç ekran, ikisi yeni. Üçüncüsü **mevcut** `FirstRunScreen` (`PinScreens.kt:59`), tek satırı
değişmiyor. `Atla` her iki yeni ekrandan da **PIN ekranına** iniyor: tanıtım atlanır, kurulum
atlanmaz. PIN kaydedildikten sonra veli **Ebeveyn** sekmesine düşer.

### 3.2 Ekran 1 — Karşılama

| Öğe | Metin |
|---|---|
Üst bar | `eytb` · sağda metin düğmesi **`Atla`** |
Başlık (`headlineMedium`) | **Listede olmayan video açılmaz.** |
Tek cümle (`bodyLarge`, `onSurfaceVariant`) | Kanal listesini sen belirlersin; çocuk yalnız o kanalları görür. |
Birincil düğme | **Başla** |

### 3.3 Ekran 2 — Nasıl çalışır

| Öğe | Metin |
|---|---|
Üst bar | `eytb` · sağda metin düğmesi **`Atla`** |
Başlık | **Üç ayar senin elinde.** |
Satır 1 (`EytbSectionTitle` + tek cümle) | **Kanallar** — İzin verdiğin kanallar. Liste boşsa hiç video yok. |
Satır 2 | **Günlük süre** — Bir günde toplam kaç dakika izlenebilir. |
Satır 3 | **İzleme saati** — Hangi saatler arasında açılabilir. |
Alt cümle (`bodySmall`) | Üçü de Ebeveyn sekmesinde; PIN olmadan açılmaz. |
Birincil düğme | **PIN belirle** |

Ekran adları `ParentScreen.kt:388` (**Kanallar**), `:746` (**Günlük süre**), `:791`
(**İzleme saati**) ile birebir aynı — tanıtım, gideceği yeri kendi adıyla söylüyor. `GLOSSARY.md`
terimleri korunuyor ("günlük bütçe" yerine ekrandaki ad), "limit/kota/süre sınırı" yasak
(`GLOSSARY.md:105` çevresi, `_Avoid_` satırları).

### 3.4 `Atla` nerede duruyor

- `EytbTopBar(title = "eytb", actions = { … })` — `EytbChrome.kt:91-95`'te `actions: @Composable RowScope.() -> Unit` **zaten var**, yeni chrome yazılmıyor.
- `TextButton` (M3), `heightIn(min = EytbMetrics.TouchTarget)` (48 dp), etiket **`Atla`**, tek kelime, iki ekranda **aynı piksel konumunda**.
- **Asla devre dışı değil**, **asla gizlenmiyor** (Flow'un `OnboardingScaffold.kt:74` davranışının tersi), ve **tek dokunuşta tanıtımın tamamını** bitiriyor (`next()`in tersi).
- Dokunma hedefi 48 dp: `EytbMetrics.TouchTarget` (`EytbChrome.kt:109-111` kullanımı).

### 3.5 Ne yazıyor, nerede okunuyor

- Yazma **tek noktada**: tanıtımdan çıkarken (`Başla`→ekran 2, `PIN belirle`, `Atla` — üçü de
  aynı `onLeaveIntro()`), **ekran değişmeden önce**; süreç ölürse tekrar oynatılmasın.
- Okuma **tek noktada**: `EytbRoot` içinde `container.pinState()`ın yanında (`EytbRoot.kt:232`),
  aynı `container.revision` yenilemesiyle.
- Ekran içi ilerleme `rememberSaveable` (döndürmede korunur); diske yalnız "gördü" yazılıyor,
  "hangi ekrandaydı" yazılmıyor — 2 ekran için `SavedStateHandle` karmaşası (Flow'un
  `OnboardingViewModel.kt:211-221`'i) gereksiz.

### 3.6 Sonradan yeniden açma

- `Screen.Intro` durağı + `backTarget(Screen.Intro) = Screen.Parent` (`EytbRoot.kt:208-226`
  tablosuna bir satır) + `Screen.isChild` listesine ekleme (`EytbRoot.kt:187-195`): kilit
  (bütçe/pencere) açıkken tanıtım da kapanır, diğer çocuk durakları gibi.
- Giriş noktası: `Ebeveyn` sekmesi, `Görünüm` kartından (`ParentScreen.kt:837`) sonra küçük bir
  kart — `EytbSectionTitle("Tanıtım")` + `TextButton("Tanıtımı yeniden gör")`.
- Yeniden açma **bayrağa dokunmaz** (zaten `true`), **PIN sormaz** (veli zaten PIN'in arkasında),
  ve çıkışta Ebeveyn'e döner.

---

## 4. İlk-açılış bayrağı — cihaz düzeyi, ve neden

**Karar: cihaz düzeyinde**, `ParentStore`'un mevcut `SharedPreferences` dosyasında
(`ParentStore.kt:67-68`, `PREFS_FILE`), anahtar `intro_seen`, `Boolean`, `.commit()` ile
(dosyadaki bütün yazımlar böyle: `ParentStore.kt:107,121,140,210`).

### Neden profil düzeyinde değil

1. **İlk açılışta profil yok.** `profiles()` `profiles_order` anahtarından okunuyor ve kurulumdan
   önce boş `[src: ParentStore.kt:80-87]`; `activeProfile()` boşsa **sentetik**
   `defaultProfile()` döndürüyor `[src: ParentStore.kt:96]`. Profil başına bayrak ya var olmayan
   bir kimliğe yazılır, ya `ProfileId.DEFAULT`a yazılıp ilk gerçek profil (`addProfile`,
   `ParentStore.kt:114-123`) tarafından gölgelenir → tanıtım **ikinci kez** gelir.
2. **İkinci çocuk = ikinci tanıtım.** Veli, çocuğunun profilini eklerken aynı anlatımı yeniden
   okumak zorunda kalır; duvar tam olarak kurulumun ortasında, en can sıkıcı yerde olur.
3. **Muhatap cihazın velisi, çocuk değil.** Öğretilen şey "bu cihazda ebeveyn modu nasıl
   çalışır"; PIN'in sahibi kim ise odur. Bu yüzden `setup_done` ve PIN kaydıyla **aynı kapsam**.
4. **Profil silme tanıtımı etkilemez.** Ticket 44 (`ProfileDeletion`, `ParentStore.kt:161-180`)
   profili siler; bayrak cihazda kaldığı için tanıtım dönmez. Profil düzeyinde olsaydı, "son
   profil silinemez" kuralıyla birlikte tanıtımın hangi profile ait olduğu sorusu da doğardı.

### Sıfırlama / veri temizliği

- **Ticket 45 sıfırlaması:** `ResetStore.PARENT` → `ParentStore` dosyasının tamamı siliniyor
  `[src: ResetPlan.kt:36]`; `setup_done` da onunla gidiyor (`ParentStore.kt:216-221` belgeliyor).
  `intro_seen` aynı dosyada olduğu için **bedava** siliniyor → uygulama ilk kuruluma döner ve
  tanıtım yeniden gelir. **Yeni `ResetStore` girdisi yok, `ResetPlanTest` değişmiyor** — bu,
  ayrı bir `IntroStore` açmaya karşı belirleyici mühendislik argümanı (9. depo = exhaustive
  `when` + tamlık nöbetçisi).
- **Ayarlardan uygulama verisi temizleme:** aynı sonuç, dosya yok olur.
- **Yeniden yükleme (üzerine kurulum):** veri korunur → tanıtım görünmez. Doğru davranış.

### API yüzeyi (tahmini ~18 satır)

`ParentStore`: `fun introSeen(): Boolean` / `fun markIntroSeen()`. `AppContainer`: iki delege
+ `bump()` (aynı desen: `completeSetup`, `AppContainer.kt:1508-1523`).

---

## 5. Reddedilen anti-pattern'ler

| Anti-pattern | Neden reddedildi |
|---|---|
**Feed üstünde tur / coach mark** | (a) İşaret edilecek bir şey yok: ilk açılışta allowlist boş, feed boş. (b) `ChildFeed` düzenine çapa koymak, sekmeler/görünüm değiştikçe (ticket 34, 38) bakım borcu. (c) Flow'da böyle bir mekanizma yok `(bulunamadı, §1.4)`. (d) Çocuğa ders veren bir tur olurdu — istek 4'ün ihlali. |
**Otomatik oynayan video/ses** | Bütçe önplan süresini sayıyor; tanıtım videosu çocuk modunda görülürse çocuğun gününden çalar. Ayrıca sessiz başlatma, mobil veride izinsiz veri. |
**"İleri ileri ileri" karusel, kaçışsız** | Flow'un kendi kusuru: üst bar WELCOME'da hiç çizilmiyor `[src: OnboardingScaffold.kt:74]` ve "Skip" tek adım ilerletiyor `[src: OnboardingScreen.kt:127 → OnboardingViewModel.kt:109-112]`. Görünür düğme + tam atlama dışında hiçbir varyantı kabul etmiyoruz. |
**Çocuğa soru sormak** | Tanıtım `PinState.NeedsSetup` dalında; o dalda `ChildFlow` yok `[src: EytbRoot.kt:263-288]`. Profil düzeyinde bayrak bu garantiyi bozardı (§4). |
**Tanıtımda izin/bildirim istemek** | NewPipe precedent'i: ilk çalıştırmada güncelleme-izin diyaloğu sorulmuyor `[src: references/newpipe/.../MainActivity.java:197-200]`. Android de bildirim iznini kullanım anında istemeyi öneriyor `[doc: developer.android.com/develop/ui/compose/notifications/notification-permission]`. |
**"Yenilikler" diyaloğu ilk açılışta** | İlk açılışın işi kurulum; sürüm notu güncelleme sonrasına ait (NewPipe'ın yaptığı gibi, ilk çalıştırmada değil). |
**Flow'un 6 adımlı sihirbazını aynen almak** | `ChannelsStep`/`ImportStep`, `ParentScreen`'in "Kanallar"/"Kanal ekle"/içe aktarma bölümleriyle **çakışır** (`ParentScreen.kt:388,451`; `ImportSection.kt`) → aynı işi yapan iki yer. `Interests`/`Artists`/`Alerts` ise eytb'de karşılığı olmayan bir motora hizmet ediyor (ADR-0008: öneri havuzu = allowlist). |
**İlk-açılışı yan etkiden türetmek** | LibreTube'un `HACK`i (`WelcomeActivity.kt:91-92`, "feed yüklendi mi") ve NewPipe'ın tercih-sürümü anahtarı (`App.kt:90-94`) `[src]`: ikisi de sıfırlamada/göçte yanlış cevap verir. Açık, tek yazma noktalı bayrak. |

---

## 6. Ticket önerisi

`.scratch/eytb-v1/issues/` altında en yüksek numara **50**; öneriler **51, 52, 53**.

### Ticket 51 — `intro_seen` bayrağı + saf tanıtım durum makinesi (arayüz yok)

**Ne:** `:app` içinde Android'siz `IntroFlow` (`IntroScreen.Welcome | HowItWorks`, `advance()`,
`skip()`, `back(): IntroScreen?` — ilk ekranda `null`), `ParentStore.introSeen()/markIntroSeen()`,
`AppContainer` delegeleri + `bump()`.

**Kabul:**
- [ ] `tanitim ilk acilista baslar` · `atla iki ekrani birden gecer` · `ilk ekranda geri sisteme kalir`
      · `bayrak cikista bir kez yazilir` · `sifirlama sonrasi tanitim yine gelir` — `:app:testDebugUnitTest` yeşil
- [ ] `ResetPlanTest` **değişmedi** ve yeşil (bayrak mevcut `ParentStore` dosyasında)
- [ ] `PinState.Ready` iken `introSeen` ne olursa olsun tanıtım çizilmiyor (saf karar fonksiyonu testi)

**Cihaz:** `adb shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump`
→ `"intro":{"seen":false}`; `… --es op reset --es confirm SIFIRLA` sonrası aynı alan `seen:false`;
`… --es op intro --es seen true` (bu ticket'ta eklenecek **debug-only** op, ~4 satır
`DebugBridge.kt:80` çevresindeki `when (op)`e) sonrası `seen:true`, uygulama açılışında tanıtım yok.

### Ticket 52 — İki ekran, `Atla`, ilk kurulum yönlendirmesi

**Ne:** `IntroWelcomeScreen`, `IntroHowItWorksScreen`; `PinState.NeedsSetup` dalında
`FirstRunScreen`in **önüne** (`EytbRoot.kt:264`). `Atla` `EytbTopBar(actions=…)` içinde
(`EytbChrome.kt:94`). **PIN kaydedildikten sonraki ilk durak `Ebeveyn` sekmesi** (bugün `Watch`,
`EytbRoot.kt:264`) — veli boş feed'e değil, kanal ekleyeceği yere düşsün.

**Kabul:**
- [ ] İki ekranda `Atla` aynı konumda, 48 dp, asla gizli/devre dışı değil; tek dokunuş → PIN ekranı
- [ ] `Başla` → ekran 2; `PIN belirle` → PIN ekranı; `Atla` → PIN ekranı (üç yol da tek bayrak yazımı)
- [ ] Döndürmede ekran korunuyor (`rememberSaveable`), `Atla` kaybolmuyor
- [ ] `PinState.Ready` olan bir cihazda tanıtım hiç çizilmiyor (`EytbRoot.kt:257-288` dalı)
- [ ] PIN kaydı sonrası açılan sekme `Ebeveyn`

**Cihaz (telefon):** taze kurulum → karşılama görüntüsü (`reports/ticket-52/01-karsilama.png`,
`02-atla-konumu.png`); `Atla` → PIN ekranı (`03-pin.png`); PIN kaydet → `Ebeveyn` (`04-ebeveyn.png`);
`dump` → `"intro":{"seen":true}`; `am force-stop` + aç → tanıtım yok, doğrudan feed. Döndürme:
`settings put system user_rotation 1` → aynı ekran → **eski değere geri al** (AGENTS.md istisnası).

### Ticket 53 — Ebeveyn'den yeniden açma

**Ne:** `Screen.Intro`, `backTarget` tablosuna `Screen.Intro -> Screen.Parent`
(`EytbRoot.kt:208-226`), `Screen.isChild` listesine ekleme (`EytbRoot.kt:187-195`); Ebeveyn
sekmesinde `Tanıtım` kartı (`ParentScreen.kt:837` "Görünüm"den sonra).

**Kabul:**
- [ ] Ebeveyn → `Tanıtımı yeniden gör` → aynı iki ekran; `Atla`/son düğme → **Ebeveyn**'e döner
- [ ] Yeniden açma `intro_seen`e yazmıyor (`dump` öncesi/sonrası aynı), PIN sormuyor, hiçbir veriyi
      değiştirmiyor
- [ ] `backTarget` tablo testi yeni satırı okuyor; `isChild` kapsamı testi tanıtımı kapsıyor
- [ ] Bütçe/pencere kilidi açıkken (`Screen.Gate` dışı) tanıtım çocuk durağı gibi kapanıyor

**Cihaz:** Ebeveyn → Tanıtım → cihaz geri tuşu → Ebeveyn (`05-geri.png`); `dump` iki kez okunur,
`seen` değişmemiş.

---

## 7. Açık kalanlar

- `EytbTopBar`ın `actions` slotuna `TextButton` koymanın 56 dp yükseklikte (`EytbChrome.kt:100`)
  48 dp dokunma hedefiyle çakışmadığı **cihazda** doğrulanmalı (tahmin: çakışmıyor, `Row`
  `height(56.dp)` ve düğme 48 dp).
- Min genişlik/yatay yerleşim (giriş ekranı klavyesi, katlanır) bu dokümanın kapsamı dışında;
  tablet araştırması ayrı dokümanda.
- Tanıtım metinlerinin okunabilirliği 6–15 yaş hedef kitlesinde **ölçülmedi** — metinler veliye
  hitap ettiği için ölçüm veliyle yapılmalı (inferred).

---

## 8. Okunan dosyalar

`references/flow`: `ui/screens/onboarding/{OnboardingModels,OnboardingScreen,OnboardingScaffold,WelcomeStep,OnboardingSteps,ReadyStep}.kt`,
`data/recommendation/OnboardingCompleter.kt`, `data/local/PlayerPreferences.kt:1710-1722`,
`ui/FlowApp.kt:166-187`, `ui/screens/settings/taste/TasteViewModel.kt:245-251`,
`ui/components/shared/{FlowActionButton,FlowSegmentedProgress,FlowShapeMotion}.kt` (yalnız boyut/grep),
`app/src/test/.../OnboardingViewModelTest.kt`.

`references/libretube`: `ui/activities/WelcomeActivity.kt`, `ui/activities/MainActivity.kt:108-125`,
`res/layout/activity_welcome.xml`, `ui/models/WelcomeViewModel.kt` (boyut), `res/values/strings.xml` (grep).

`references/newpipe`: `App.kt:55-100`, `MainActivity.java:185-215`, `settings/NewPipeSettings.java:150-170`.

`eytb`: `app/src/main/kotlin/dev/eytb/{EytbRoot,PinScreens,ParentStore,ResetPlan,StartupGate,AppContainer,ParentScreen,EytbChrome}.kt`,
`docs/ATTRIBUTION.md`, `docs/GLOSSARY.md`, `.scratch/eytb-v1/issues/45-sifirla-unutulan-pin.md`,
`app/src/debug/kotlin/dev/eytb/debug/DebugBridge.kt`.
