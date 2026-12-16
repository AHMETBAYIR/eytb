# Çoklu dil desteği — yöntem araştırması (2026-12-16)

Soru: **eytb'ye (Kotlin + Jetpack Compose, Android-only, minSdk 26 / target 36, APK GitHub Releases)
çoklu dil desteği eklemek için en uygun yöntem nedir?** Kapsam: arayüz metinleri, biçimlendirme
(sayı/tarih), dil seçimi (sistem / uygulama başına / uygulama içi), modül sınırları, geçiş planı.
Kaynaklar bölüm sonundaki birincil belgelerdir (erişim: 2026-12-16).

## Özet — öneri

1. **Metinler Android'in kendi string resource sistemi**: varsayılan `res/values/strings.xml`
   **Türkçe** (bugünkü dil = geri düşüş dili), yeni diller `res/values-<dil>/strings.xml`
   (ilk hedef: `values-en`). Compose'da `stringResource(...)`, çoğul için `pluralStringResource(...)`
   (`developer.android.com/develop/ui/compose/resources`).
2. **Compose Multiplatform Resources ve Lyricist kullanılmaz** — ilki KMP içindir, ikincisi KSP
   üretimi ister (KSP bu repoda Kotlin sürümüne kilitli) ve çoğul kategorilerinde sınırlıdır.
   Üçüncü taraf KMP/KSP bağımlılığı olmadan resmî yol yeterli.
3. **Dil seçimi**: Android 13+ sistem "Uygulama dilleri" için `android:localeConfig` /
   AGP'nin otomatik `generateLocaleConfig` üretimi (AGP >= 8.1, compileSdk >= 33 — bu proje AGP
   8.13.2 / compileSdk 36). Uygulama içi seçici (ör. Ebeveyn ekranında "Uygulama dili") isteniyorsa
   **resmî geriye uyumlu yol `AppCompatDelegate.setApplicationLocales`** (AppCompat 1.6.0+):
   `AppCompatActivity`'e geçiş + AppCompat temalı tema + API ≤ 32 için `autoStoreLocales` servis
   girdisi (veya kendi depolaması) + `gradle/verification-metadata.xml` güncellemesi. Alternatif
   yalnız API 33+ `LocaleManager` (framework) ile çalışır; 26–32 için kendi sarmalayıcı kod gerekir.
4. **Saf JVM modülleri (`:gate`, `:policy`, `:playback`, `:download`) metin üretmeye devam etmez**:
   kod/yapı döndürür (`DenyReason` → `DenyTexts` deseni zaten doğru), metne `:app`'te çevirir.
5. **Biçimlendirme locale'e bağlanır**: sabit `tr`/`US` varsayan sayı/tarih yardımcıları
   parametreleştirilir; `uppercase()/lowercase()` çağrıları `Locale` alır; göreli tarih
   (`UploadedAtText`) yapıya çevrilip `:app`'te çoğul kaynaklarıyla yazılır.
6. **Geçiş aşamalı**: (a) altyapı + test bekçisi, (b) `:app` ekranları (Flow UI 92 dosya dahil),
   (c) modül metinleri → kod, (d) İngilizce çeviri, (e) (istenirse) uygulama içi dil seçici.

## 1. Bugünkü durum (ölçüm)

| Ölçüm | Değer |
|---|---|
| `app/src/main/res/values/strings.xml` | **1 anahtar** (`app_name`) |
| `stringResource(...)` / `R.string.*` gerçek kullanımı | **0** (8 grep eşleşmesi yalnız KDoc/uyarlama notu) |
| Flow UI (`app/.../ui/flow`) | 92 dosya, 11 161 satır; kaba literal sayımı 352, **kullanıcı-metni adayı 144** |
| `:app` kökü (ekran + mantık, Flow UI hariç) | 101 dosya, 23 334 satır; kaba literal 1 700, **aday 695** |
| `stringResource` uyarlama notu | Flow kopyasında `R.string.*` → **Türkçe literal** dönüşümü yapılmış (ör. `PlayerSettingsPages.kt:32`, `PlaylistCompactRow.kt:34`) |

"Kullanıcı-metni adayı": yorum satırları atıldıktan sonra Türkçe karakter içeren ya da boşluklu
ve büyük harfle başlayan string literal'leri (kaba regex; log/istisna metinlerini de sayabilir).
Gerçek kaynak sayısı büyük olasılıkla **~500–800** aralığında.

**Biçim / locale varsayımları (çeviri eklenince kırılacak noktalar):**

| Yer | Bugünkü durum |
|---|---|
| `app/.../PlayerStatistics.kt:213` `oneDecimal` | `String.format(Locale.US, "%.1f", v).replace('.', ',')` — ondalık ayırıcı **her zaman virgül**; `formatSeconds/formatSpeed/...` hep buradan |
| `app/.../settings/AudioTrackLabels.kt:17` | `DISPLAY_LOCALE = Locale.forLanguageTag("tr")` — dublaj dil adları her zaman Türkçe |
| `app/ChannelDisplay.kt:79` | `uppercase(Locale.forLanguageTag("tr"))` (baş harf) |
| `app/ProfilesScreen.kt:172`, `DownloadSheetChoices.kt:93/101`, `PlayerSettingsState.kt:253` | `uppercase()` / `lowercase()` — **Locale'siz** (Türkçe/Litvanca kuralları sürpriz yapabilir); kimlik/kodek için `Locale.ROOT` doğru |
| `gate/UploadedAtText.kt:62-68` | `:gate` Android'siz kalsın diye göreli tarih **sabit Türkçe şablonlarla** ("3 gün önce", "az önce"); KDoc açıkça "cihaz diline göre değişmiyor" diyor; `UploadedAtTextTest` metinleri bekliyor |
| `download/DownloadPreflight.kt`, `DownloadRows.kt` | `oneDecimal` yardımcıları (kB/MB/GB) — kendi ondalık biçimleri |
| `Manifest` | `android:supportsRtl="true"` **var**; Activity `configChanges` içinde `locale\|layoutDirection` **var** (dil değişince Activity yeniden kurulmuyor) |
| `res/values/themes.xml` | `Theme.Eytb` = `android:Theme.Material.Light.NoActionBar` — **platform teması** (AppCompat teması değil) |
| `MainActivity` | `ComponentActivity` (AppCompat bağımlılığı yok) |
| Bağımlılık doğrulama | `gradle/verification-metadata.xml` etkin; `app/build.gradle.kts:123-125` yeni bağımlılık satırının doğrulamayı düşürebileceğini not ediyor |

**Ekran dışı (saf JVM) kullanıcı metinleri:** `:gate` → `UploadedAtText`, `ChannelImport.summary`
("12 eklendi, 2 zaten vardı, 1 çözülemedi"); `:playback` → `PlayerFailures` başlık/ipucu
("İnternet yok", "Bu cihaz bu videoyu oynatamıyor", `PlayerFailure.kt:198-236`),
`PlaybackOutcome.Unavailable.detail` (yalnız loga gider); `:download` → `DownloadErrors.detail`
("yer yok", "izin yok", `DownloadErrors.kt:21-45`); `:policy` → `DenyReason` **kod**,
metin `:app/DenyTexts.kt`'ta (doğru desen). `:app/AppUpdates.kt` sürüm notlarını GitHub Release
`body`'sinden alır — **sunucudaki not Türkçe**, tek dildir.

## 2. Yöntem seçenekleri

### A. Android string resource + Compose `stringResource` (önerilen)

Resmî kılavuz: *"don't hardcode any strings. Instead, declare all your strings as resources in a
default `strings.xml` file"* (`localization`); Compose için `stringResource` /
`pluralStringResource` (`compose/resources`). Artı: sistem dili ve uygulama-başına dil ile
doğrudan uyumlu, çeviri araçlarının (Android Studio, Weblate, Crowdin) standart girdisi, `@Preview(locale=…)`,
RTL desteği, format argümanı `stringResource(R.string.x, arg)`. Eksi: tek seferlik büyük
çıkarım (literal → `strings.xml` + `stringResource`), XML kaçış kuralları (`'`, `%`, `<`).

Temel mekanik (birincil belgelerden):
- Varsayılan `res/values/strings.xml` **eksiksiz** olmalı; eksik varsayılan kaynak desteklenmeyen
  dilde **çökme** demek (`localization`). Varsayılan dosya bizde **Türkçe** olur (desteklenmeyen
  dil Türkçe'ye düşer).
- Kısmi çeviri serbest: `values-en/strings.xml`'ta olmayan anahtar varsayılana düşer.
- `translatable="false"` (marka `eytb`, format token'ları), `formatted="false"` (literal `%`),
  `<xliff:g id="…" example="…">%1$s</xliff:g>` (çevirmene bağlam), konumsal argüman `%1$s` / `%2$d`.
- Kaçış: XML'de `'` → `\'` (ya da tüm metni çift tırnak içine almak), `&` → `&amp;`, `<` → `&lt;`;
  Android `@` ve `?`'yi baştaysa kaçırır (`\@`).
- Çoğullar: `<plurals>` + `pluralStringResource(id, quantity, quantity)` (sayı `%1$d` içeriyorsa
  **count iki kez** geçirilir; `compose/resources`). Kategoriler `zero/one/two/few/many/other` —
  Türkçe'de fiilen yalnız `other` kullanılır ("1 video", "2 video"); İngilizce `one`/`other` ister.
  `string-resource` belgesi çoğulun **yalnız dilbilgisi gereği** için kullanılmasını, sayı
  içermeyenlerde kaçınılmasını söylüyor. API 24+ `android.icu.text.MessageFormat` da mümkün
  (minSdk 26).

### B. Compose Multiplatform Resources (`composeResources/`, `org.jetbrains.compose.components:components-resources`)

JetBrains belgesi bunu **Kotlin Multiplatform** projeleri için anlatıyor (`commonMain`,
`composeResources/values`, kaynak üretici erişimciler `Res.string.*`). Bu uygulama Android-only
ve Compose Multiplatform plugin'i kullanmıyor; aynı işi Android XML resource'ları + `stringResource`
zaten yapıyor. Yeni dil için ekstra bir dizin/plugin katmanı getirir, fayda yok. **Kullanılmaz.**

### C. Lyricist (üçüncü taraf, MIT)

Compose için KSP ile tip güvenli `data class Strings` üretimi (`adrielcafe/lyricist`, API 21+).
Artı: parametreli metinlerde tip güvenliği, Kotlin dilinde çoğul `when`. Eksi: **KSP zorunlu**
(bu repoda KSP Kotlin sürümüne kilitli — `libs.versions.toml:27`), belgelerine göre XML işleyicisi
`few`/`many` çoğul değerlerini desteklemiyor, Android'in sistem per-app dil API'leriyle ilişkisi
ayrıca kurgulanmalı, yeni bir bakım yüzeyi. **Kullanılmaz.**

### D. Kotlin içi sözlük + `CompositionLocal` (özel çözüm)

`object Strings { val title get() = … }` + `LocalStrings`. Hızlı görünür ama Android'in
`stringResource`, sistem per-app dil, `Locale` kaynakları, `@Preview(locale)` ve çeviri araçları
zincirinin dışında kalır; "ikinci sözlük" riski yüksek. **Kullanılmaz.**

### E. Dil seçimi mekanizması (A'dan bağımsız karar)

| Yol | Nasıl | Ne zaman |
|---|---|---|
| **Sistem dili** | Yalnız `values-<dil>`; kullanıcı cihaz diliyle alır | En düşük maliyet; seçici yok |
| **Uygulama başına dil (13+)** | `res/xml/locale_config.xml` + manifest `android:localeConfig` **veya** AGP otomatik `androidResources { generateLocaleConfig = true }` + `res/resources.properties` (`unqualifiedResLocale = tr`) — sistem Ayarlar > Uygulama Dilleri'nde görünür | Kullanıcı sistem ayarından uygulama dilini seçebilsin |
| **Uygulama içi seçici, geriye uyumlu** | `AppCompatDelegate.getApplicationLocales()` / `setApplicationLocales(LocaleListCompat.forLanguageTags("en"))`; **AppCompat 1.6.0+**, **`AppCompatActivity` şart** (belge: "If you're using Compose with setApplicationLocales, you must extend your activity from AppCompatActivity. Otherwise, setting the app locale won't work."); API ≤ 32 için `AppLocalesMetadataHolderService` + `autoStoreLocales=true` (ana thread'de blocking okuma uyarısı) veya kendi depolaması (`attachBaseContext`'te, API ≤ 32'ye kapılı) | Ebeveyn ekranında "Uygulama dili" satırı; 13+'da sistem ayarıyla otomatik senkron |
| **Framework API (13+) + kendi geriye uyum kodu** | `LocaleManager.applicationLocales = LocaleList(...)` (yalnız API 33+); 26–32 için `attachBaseContext`'te `Configuration.setLocale` + `recreate()` + SharedPreferences | AppCompat bağımlılığı **istemiyorsanız**; daha çok kod, daha çok risk |

Ek notlar (birincil belgeler):
- `setApplicationLocales` **"Added in 1.6.0"**; "a `LocaleList` configuration change will occur in
  each [host]… may result in those components being recreated, **depending on their manifest
  configuration**"; API 33+ depolamayı kendisi yönetir.
- AppCompat **1.7.0-alpha03**: `LocaleManagerCompat.getApplicationLocales()`,
  `ContextCompat.getString()`, `ContextCompat.getContextForLanguage()`,
  `ConfigurationCompat.setLocales()` (Activity dışı bağlamlarda per-app locale okuma).
- `resourceConfigurations += ["tr", "en"]` (app-languages belgesi) APK'ya kütüphane
  kaynaklarından sızan dilleri kısar.
- `Locale` okuma: Compose'da `LocalConfiguration.current.locales[0]` (`localization`).

## 3. Önerilen yöntem (bu proje için)

1. **Resource düzeni**: `app/src/main/res/values/strings.xml` = **Türkçe varsayılan**;
   `values-en/strings.xml` = İngilizce. Anahtar adı `<ekran>_<öğe>` (ör. `player_settings_title`,
   `parent_budget_left`), bağlam yorumu (`<!-- … -->`) kaynakta.
2. **Compose**: `Text(stringResource(R.string.…))`; parametreli metinler `stringResource(id, arg…)`;
   çoğul `pluralStringResource`; XML'den gelen stilli metin gerekirse `AnnotatedString.fromHtml`
   (`string-resource`).
3. **Locale'e duyarlı yardımcılar**:
   - `oneDecimal(v)` → `NumberFormat`/`String.format(currentLocale, …)`; `PlayerStatistics`
     ve `Download*` ortak bir `formatNumber(locale, …)` kullanır.
   - `AudioTrackLabels.DISPLAY_LOCALE` → mevcut Compose `Locale`/`LocalConfiguration`'dan gelir
     (`languageDisplayName(tag, locale)`), sabit `tr` kalkar.
   - `uppercase()/lowercase()` çağrıları: kullanıcıya gösterilen dönüşümlerde UI locale'i, kod/kimlik
     karşılaştırmalarında `Locale.ROOT`.
   - Göreli tarih: `:gate/UploadedAtText` **metin değil** yapı döndürür (ör. `AgeBucket(unit, count)`),
     `:app` `plurals` ile yazar ("%1$d gün önce" / "%1$d day(s) ago"); zaman dilimi mantığı
     `:gate`'te kalır (testler sayı/sınır üzerinden koşar, metin testleri `:app`'te).
4. **Modül sınırı**: `:policy`, `:gate`, `:auth`, `:data-index`, `:data-extractor`, `:lists`,
   `:playback`, `:download`, `:crash` **Android'siz ve dilsiz** kalır: kullanıcıya gösterilen
   metin için kod/enum/sayı döndürür. Bugünkü örnekler: `DenyReason` → `:app/DenyTexts.kt`.
   Taşınacaklar:
   - `:playback/PlayerFailures` başlık/ipucu → `FailureKind` + parametreler (`hasDownloads`,
     `lowerOption != null`) `:app`'e taşınır (`PlayerFailureNotice` zaten `kind` taşıyor).
   - `:gate/ChannelImport.summary` → `(added, duplicates, unresolved)` sayıları → `:app` metni
     (çoğul kaynakları).
   - `:download/DownloadErrors.detail` zaten `DownloadFailure` türünü taşıyor → kullanıcıya
     gösterilen satır `:app`'te türden türetilir; `detail` log/teşhis için kalır.
   - `PlaybackOutcome.Unavailable.detail` yalnız loga gider (bugünkü kural) → çevrilmez.
   - Log satırları, `require` mesajları, audit olayları kullanıcıya gitmez → Türkçe kalır.
5. **Per-app dil**: `androidResources { generateLocaleConfig = true }` + `res/resources.properties`
   (`unqualifiedResLocale = tr`) — AGP 8.13.2 / compileSdk 36 koşulunu karşılıyor. Otomatik üretim
   kullanılırsa elle `locale_config.xml` **oluşturulmaz** (belge: ikisi birlikte build hatası).
   `defaultConfig { resourceConfigurations += listOf("tr", "en") }` ile APK süzülür.
6. **Uygulama içi dil seçici (istenirse, ebeveyn ekranı)**: `androidx.appcompat:appcompat`
   (Apache-2.0, GPL-3.0 uyumlu) eklenir; `MainActivity` `AppCompatActivity` olur; tema
   `Theme.AppCompat.*` tabanlı yapılır (`themes.xml` bugün platform teması); manifest'e
   `AppLocalesMetadataHolderService` (`enabled=false`, `autoStoreLocales=true`) girer; seçim
   `AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))` ile yapılır
   ("Sistem" = `getEmptyLocaleList()`). Seçenek satırı `ParentScreen`'de yalnız PIN arkasında.
   **Bedeli**: yeni bağımlılık + `verification-metadata.xml` güncellemesi, taban sınıf/tema değişimi,
   `configChanges` etkileşimi (aşağıda), API ≤ 32 için servis girdisi.
7. **Test/CI**:
   - JVM birim testi (Android'siz): `strings.xml` dosyalarını ayrıştırıp **anahtar eşitliği**,
     **yer tutucu eşitliği** (`%1$s` kümeleri), boş çeviri yokluğu, XML kaçışı ve `translatable`
     işaretlerini doğrular; `values/` dışındaki her dosya `values/`'taki anahtarların alt kümesi olmalı.
   - Kaynak düzeyi bekçi: `app/src/main/kotlin`'de `ui/` altında kullanıcı-metni literal'i
     kalmadığını (izinli istisnalar listesiyle) tarar — geçişin "yarım" bitmesini engeller.
   - Android Lint'in `MissingTranslation`/`ExtraTranslation`/`UnusedResources` denetimleri
     (belgeli) çeviri parity'si için ek kapı olabilir; lint bu repoda CI'da koşmuyor.
   - Cihaz: `tools/ui.sh`/`op ui` + `@Preview(locale = …)`; sahte uzun metin/pseudo-locale
     (`en-XA`) ile taşma kontrolü (belge: `localization` "Test with composables previews/pseudolocales").
8. **Çeviri akışı**: TR→EN ilk çeviri elle; sonrası için Android Studio Translations Editor ya da
   dış araç (Weblate GPL uyumlu; Crowdin/POEditor). `values/` = TR (kaynak), `values-en/` = hedef.

## 4. Riskler ve tuzaklar

- **`configChanges` içinde `locale|layoutDirection` var** (manifest: "yazı boyutu/dil değişimi
  etkinliği yeniden kuruyor…" notuyla eklenmiş). AppCompat belgesi: `setApplicationLocales`
  Activity'yi **manifest yapılandırmasına bağlı olarak** yeniden kurar; "unless your app handles
  locale configuration changes by itself". Bu durumda dil değişimi yeniden kurulum tetiklemeyebilir
  → `stringResource` yeni dili almayabilir. Çözüm seçenekleri: (a) `locale|layoutDirection`'ı
  `configChanges`'ten çıkar (rota artık `rememberSaveable` — `ScreenSaver`), (b) `onConfigurationChanged`
  içinde durumu güncelle, (c) seçimden sonra kontrollü `recreate()`; cihazda sınanmalı.
- **AppCompatActivity + platform teması**: `Theme.Eytb` `android:Theme.Material.*`'tan türüyor;
  AppCompat tabanı AppCompat teması ister (`Theme.AppCompat.*`), tema değişikliği Compose'a
  görünmeden yapılmalı (Compose kendi Material3 temasını kullanıyor).
- **Bağımlılık güncelleme**: `gradle/verification-metadata.xml` var (`app/build.gradle.kts:123-125`).
  `appcompat` eklemek doğrulama dosyasının güncellenmesini gerektirir (ağırlıklı geçiş).
- **Dil seçici ekranını gizlilik/çocuk kuralı**: uygulama dili değiştirme **ebeveyn** yüzeyinde
  olmalı (çocuk ayarları değiştirmemeli); `ParentSession`/PIN arkasında.
- **Varsayılan resource eksikliği** → desteklenmeyen dilde Force Close (`localization`).
  `values/` Türkçe tam olmalı; `values-en` kısmi olabilir.
- **XML kaçışı**: `'` (`\'` / çift tırnak), literal `%` (`formatted="false"`), `&`, `<`;
  string içinde HTML gerekiyorsa `&lt;b>` + `AnnotatedString.fromHtml`.
- **`String.format` / `uppercase()`**: varsayılan `Locale` bağımlılığı; biçimlendiricilere locale
  açıkça geçir; sayısal olmayan dönüşümlerde `Locale.ROOT`.
- **Kullanıcı metni ile kodu ayırma**: `!` yok; testler mevcut Türkçe metinleri bekliyor
  (`UploadedAtTextTest`, `DenyTexts` vb.) → metin taşınınca testler yapıya göre güncellenir.
- **Sunucu metni**: `AppUpdates` sürüm notu GitHub Release `body`'sinden gelir (Türkçe);
  İngilizce arayüzde bu not Türkçe kalır. İstenirse release notlarına dilli bölüm/ayrı varlık
  veya popup'ta yalnız sürüm numarası gösterilir.
- **Teşhis raporu (`DiagnosticsReport`)**: destek amacıyla tek dil (Türkçe) kalması makul;
  UI diline uydurmak ayrı iş — karar ürün sahibinde.
- **Font/RTL**: `supportsRtl` açık; ilk hedef TR/EN'de RTL yok. Arapça vb. eklenirse
  `LocalLayoutDirection`, ayna ikonlar (`autoMirrored`), sol/sağ sabit padding taraması gerekir.
- **Yeni dil/iyileştirme maliyeti**: her yeni metin önce `values/strings.xml`'e (TR) girer;
  `values-en` güncellenmezse İngilizce arayüzde Türkçe görünür (fallback) — parity testi yakalar.
- **Kapsam**: `ui/flow` uyarlamasındaki 92 dosya Flow lisans başlığını korur; `stringResource`'e
  dönüşüm "uyarlama"dır, başlık/atıf değişmez.

## 5. Geçiş planı (öneri)

| Aşama | İş | Ölçü / çıktı |
|---|---|---|
| 0. Altyapı | `strings.xml` düzeni, `resources.properties` + `generateLocaleConfig`, `resourceConfigurations`, parity testi, `oneDecimal`/`AudioTrackLabels`/`uppercase` düzeltmeleri | Kullanıcıya görünür değişiklik yok; testler yeşil |
| 1. `:app` çekirdek ekranlar | `EytbRoot`, `MainActivity`, `PinScreens`, `ParentScreen` + ebeveyn sekmeleri, `DownloadsScreen`, `PlaylistsTab`, `HistoryTab`, `ChannelsTab`, ayar/oynatıcı yüzeyleri | ~695 aday literal (kök) → `strings.xml` + `stringResource` |
| 2. Flow UI | `ui/flow` 92 dosya (player controls/settings, shared components, screens) | ~144 aday literal; Flow UI dosya başlıkları korunur |
| 3. Modül metinleri | `UploadedAtText` → yaş kovası; `PlayerFailures` → `:app`; `ChannelImport.summary`; `DownloadErrors` kullanıcı satırı | `:gate/:playback/:download` metinsiz; testler yapıya göre |
| 4. İngilizce | `values-en/strings.xml` çevirisi; parity + `@Preview(locale="en")`; cihazda ekran/taşma kontrolü (`en-XA` pseudo-locale) | `values-en` tam |
| 5. Dil seçici (opsiyonel) | `appcompat` + `AppCompatActivity` + tema + `AppLocalesMetadataHolderService` + `ParentScreen` "Uygulama dili" satırı; `configChanges` kararı; verification-metadata | 13+ sistem ayarı + uygulama içi seçici |
| 6. Yayın | Sürüm notu, `v1-kapanis` güncellemesi, cihaz kanıtı | — |

Aşama 0–2 tek başına kullanıcıya değer getirir (sistem dili İngilizce olan cihazda İngilizce UI);
5. aşama ayrı karar (yeni bağımlılık + tema/taban sınıf değişimi).

## 6. Kaynaklar (birincil; erişim 2026-12-16)

- Android — Per-app language preferences: https://developer.android.com/guide/topics/resources/app-languages
  (`LocaleManager`, `android:localeConfig`, `generateLocaleConfig` + `resources.properties`,
  `resourceConfigurations`, Compose'da `AppCompatDelegate` ve **`AppCompatActivity` şartı**,
  `AppLocalesMetadataHolderService`/`autoStoreLocales`, "must extend AppCompatActivity" uyarısı)
- Android — Localization guide: https://developer.android.com/guide/topics/resources/localization
  ("Move all strings into strings.xml", varsayılan `strings.xml` zorunluluğu/çökme uyarısı,
  `translatable`/`xliff:g`, `LocalConfiguration.current.locales[0]`, `@Preview(locale=…)`,
  pseudo-locale testi)
- Android — Compose resources (string): https://developer.android.com/develop/ui/compose/resources
  (`stringResource`, konumsal format, `pluralStringResource` — "count iki kez")
- Android — String resources: https://developer.android.com/guide/topics/resources/string-resource
  (kaçış kuralları, `translatable`/`formatted`, `<plurals>`, `zero…other`, `MessageFormat` API 24+)
- Android — `LocaleManager` API: https://developer.android.com/reference/android/app/LocaleManager
- AndroidX — `AppCompatDelegate.setApplicationLocales`: https://developer.android.com/reference/androidx/appcompat/app/AppCompatDelegate
  ("Added in 1.6.0", configuration change/recreate notu, API 33+ depolama, `autoStoreLocales`
  servisi ve StrictMode uyarısı, API ≤ 32'de AppCompatActivity bağlamı zorunluluğu)
- AndroidX — AppCompat sürüm notları: https://developer.android.com/jetpack/androidx/releases/appcompat
  (1.6.0 per-app language desteği; 1.7.0-alpha03 `LocaleManagerCompat`/`ContextCompat.getString`/
  `ConfigurationCompat.setLocales`)
- Android — Lint: https://developer.android.com/studio/write/lint (lint yapılandırması,
  `HardcodedText` örneği); `HardcodedText` denetim sayfası:
  https://googlesamples.github.io/android-custom-lint-rules/checks/HardcodedText.md.html
  (Warning, Internationalization kategorisi — doküman yalnız XML `android:text` bağlamını
  tarif eder; Compose Kotlin literal'lerini kapsayıp kapsamadığı **doğrulanamadı**, bu yüzden
  geçişte ayrı tarama bekçisi öneriliyor)
- JetBrains — Compose Multiplatform resources: https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-multiplatform-resources.html
  ve kurulum: https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-multiplatform-resources-setup.html
  (`org.jetbrains.compose.components:components-resources`, `composeResources/` — KMP odaklı)
- Lyricist: https://github.com/adrielcafe/lyricist (MIT, KSP üretimi, XML işleyicide
  `few`/`many` çoğul sınırı)
- Not: `localization-checklist` sayfası 2026-12-16'da 404 dönüyor (kullanılmadı).
