# Çökme raporlama ve gizlilik — eytb için karar

**Tarih:** 2026-12-14 · **Kapsam:** araştırma, kod değişikliği yok · **Soru:** kullanıcısı
4–15 yaş arası çocuklar olan, allowlist / izleme geçmişi / bütçe / listeler taşıyan bir
uygulamada çökme raporlaması nasıl yapılır — ve "çocuk verisi asla sızmaz" iddiası
**yapısal olarak** nasıl doğru kalır?

**Kanıt tabanı.** Yerel klonlar: `references/newpipe` @ `a3e8fde` (2026-12-07),
`references/libretube` @ `21f3528` (2026-11-28), `references/flow` @ `1ee128f` (2026-12-11).
Dış dünya: Maven Central `acra-core` POM + AAR başlıkları, `api.github.com/repos/ACRA/acra/releases/latest`,
`raw.githubusercontent.com/getsentry/sentry-java/…/SentryOptions.java`, `sentry-java` 8.68.0
(2026-12-10). Bunlar **2026-12-14**'te okundu. Bu turda açmadığım her şey **(doğrulanmadı)**
ile işaretli. Hiçbir cihaza dokunulmadı.

> **Bu belgenin en önemli bulgusu bir uyumsuzluk.** `.scratch/eytb-v1/spec.md` §39 ve §114
> "analytics yok, **çökme raporlama yok**" diyor; §154 "sunucu bileşeni yok" diyor. Yani bu
> soru bir *seçim* değil, **spec'e yazılmış bir sözü** ya korumak ya da bilinçli olarak
> değiştirmekle ilgili. Aşağıdaki öneri sözü korumanın tek yolunu gösteriyor: **belge söz
> vermiyor, "rapor" kelimesinin anlamı daraltılıyor** (§9).

---

## TL;DR

1. **ACRA, Sentry, GlitchTip: hiçbiri girmez.** Üçü de bir *toplama çerçevesidir*; güvenlikleri
   "yanlışlıkla dışlamadığın her alan sızmaz" varsayımına dayanır — bu **fail-open**dur.
   eytb'nin tamamı fail-closed (ADR-0001). Aynı gerekçe, aynı cevap.
2. **Kopyalanacak şey Flow'da zaten var:** `FlowCrashHandler` + `FlowCrashReportFormatter` +
   `CrashReportScreen` — yerel dosya, sınırlı boyut, PANİK YOK, ağ yok. AGENTS.md'nin
   "Flow'un politikaya aykırı olmayan her özelliği kopyalanır" kuralı burada doğrudan işliyor.
3. **Ama Flow'un iki parçası kopyalanmaz:** serbest metin breadcrumb'lar (§8.4, sızıntı
   yüzeyi #4) ve GitHub issue URL'ine log gömme (Flow `CrashSummaryTest` bunu kanıtlıyor).
4. **Redaksiyon whitelist ile ve modül sınırıyla kanıtlanır:** çocuk verisini tutan
   `:policy` / `:lists` / `:app` modüllerine `:crash` **derleme zamanında bağımlı değildir**.
   Sızıntı bir kod incelemesi sorusu değil, bir derleme hatası olur.

---

## 0. Ölçüt: bu uygulamada "rapor" ne demek

Cihazdan dışarı **hiçbir bayt çıkmıyorsa** ortada rapor yoktur; bir **kayıt** vardır.
Denetim kaydı (`DenialLog`, `DenialRow`) bu repoda zaten bu ayrımı yapmış durumda: cihazda,
sınırlı, yalnız veli görür, veli siler. Çökme kaydı için de aynı şekil geçerli — yeni bir
kavram icat etmiyoruz, var olan kavramın ikinci örneğini yazıyoruz.

Ölçüt üç soru:

| Soru | Kabul edilebilir cevap |
|---|---|
| Bayt cihazdan kendiliğinden çıkar mı? | **Hayır.** Yalnız velinin açtığı bir paylaşım niyetiyle. |
| Rapor hangi alanları taşır? | **Kapatılmış liste (whitelist).** Yeni alan = yeni test. |
| Kim onaylar? | **Veli, PIN arkasında.** Çocuk ne görür ne onaylar; çocuğun rızası diye bir şey yok. |

---

## 1. Mevcut açık kaynak istemciler ne yapıyor

### NewPipe — ACRA'yı *toplama* için kullanıyor, *gönderme* için değil

Okunan dosyalar: `app/build.gradle.kts:298`, `gradle/libs.versions.toml:8,84`,
`app/src/main/java/org/schabi/newpipe/App.kt:223-231`,
`app/src/main/java/org/schabi/newpipe/error/AcraReportSender.java`,
`app/src/main/java/org/schabi/newpipe/error/ErrorActivity.kt` (282 satır),
`error/ErrorInfo.kt` (364 satır).

- Bağımlılık: **yalnız `acra-core` 5.14.2** (`libs.versions.toml:8`). `acra-http`,
  `acra-dialog`, `acra-notification` **yok** — yani HTTP göndericisi hiç derlenmiyor.
- Kurulum: `CoreConfigurationBuilder().withBuildConfigClass(...)` — başka hiçbir ayar yok,
  `reportContent` **özelleştirilmemiş**, yani ACRA'nın varsayılan alan kümesi toplanıyor.
- Kendi `AcraReportSender`'ı ağ değil **ekran** açıyor: `ErrorUtil.openActivity(...)` +
  `report.getString(ReportField.STACK_TRACE)`. Otomatik yükleme yok.
- `ErrorActivity`: e-posta (`ACTION_SENDTO mailto:crashreport@newpipe.schabi.org`),
  GitHub issue sayfası, panoya kopyala, `ACTION_SEND` ile paylaş. E-posta/GitHub'a
  basmadan önce **rıza diyaloğu** (`openPrivacyPolicyDialog`, "accept/decline").
- Rapora giren alanlar (`buildJson()`): `user_action`, `request`, `content_language`,
  `content_country`, `app_language`, `service`, `package`, `version`, `os`, `time`,
  `exceptions[]`, `user_comment`. `request` alanı **kullanıcının açtığı adrestir** —
  NewPipe için bu bir arama sorgusu veya URL olabilir.

**Ders:** NewPipe'nin değerli kısmı ACRA değil, `ErrorActivity`'nin ~120 satırlık
"raporu kur → göster → kullanıcıya taşıt" mantığı. ACRA'nın o kısımdaki katkısı yalnız
"yakala ve `filesDir`'e yaz". Yani: **fikri kopyala, çerçeveyi kopyalama.**

### LibreTube — kendi handler'ı, ham `stackTraceToString()`

Okunan dosyalar: `app/src/main/java/com/github/libretube/LibreTubeApp.kt:46-48`,
`app/src/main/java/com/github/libretube/util/ExceptionHandler.kt` (40 satır).

```kotlin
if (thread.name == OKHTTP_THREAD_NAME) return      // OkHttp fırlatan thread'i yut
PreferenceHelper.saveErrorLog(exc.stackTraceToString())
defaultExceptionHandler?.uncaughtException(thread, exc)   // sonra normal şekilde çök
```

- **Ağ yok, SDK yok.** `acra|sentry|bugsnag` için `*.kts`/`*.toml` taraması boş döndü.
- Ham `stackTraceToString()` tercihlere yazılıyor — **redaksiyon yok**. Bizim için bu
  yeterli değil (§8.4), ama "kendi handler'ın 40 satırda biter" kanıtı değerli.

### Flow — zaten yerel, olgun, test edilmiş; bizim başlangıç noktamız

Okunan dosyalar: `app/src/main/java/io/github/aedev/flow/utils/FlowCrashHandler.kt` (250),
`…/FlowCrashReportFormatter.kt` (104), `…/ui/screens/crash/CrashReportScreen.kt`,
`…/ui/startup/FlowRoot.kt:100-115`, `app/src/test/…/crash/CrashSummaryTest.kt`.

| Flow'da ne var | Ölçü |
|---|---|
| Kurulum | `Thread.setDefaultUncaughtExceptionHandler`, `Application.onCreate`'den, çift kurulum korumalı |
| Kalıcılık | `SharedPreferences("flow_crash_prefs")` → `last_crash` **`commit()`** ile (süreç öldürülse de sonraki açılış görür) |
| Dosya | `filesDir/flow_crashes.log`, `MAX_CRASH_LOG_SIZE = 500_000`, aşınca `.old`'a döndür |
| Breadcrumb | `ConcurrentLinkedDeque`, **en fazla 80**, tekrarlar `×N` olarak katlanır, kayıt: `phase(48) + detail(240) + heapMb + nativeMb` |
| Cihaz bilgisi | Model, Manufacturer, Android release + SDK, Brand, Device, App Version + longVersionCode |
| Bellek | used/free/total/max heap, native heap, GC sayıları, `ActivityManager.MemoryInfo`; **yalnız OOM'da** ayrıca "holdings" |
| Ekran | Redakte edilmemiş özeti göster, panoya kopyala, `ACTION_SEND` chooser, **GitHub issue URL'ine alanları doldur** |
| Test | `CrashSummaryTest` — ~20 test; başlık/log/alan üretimini gerçekten doğruluyor |

**İki parçası bize uymuyor:** (1) serbest metin `detail` breadcrumb'ı — çağıran taraf
oraya video başlığı yazarsa hiçbir şey engellemez; (2) issue URL'ine log gömme
(`&logs=…` içinde çökmenin metni). İkisi de §8.4'te sızıntı yüzeyi olarak listeleniyor.

---

## 2. ACRA — ne yapar, ne yapmaz

**Lisans: Apache-2.0 — spec'teki "GPL-3.0" varsayımı yanlış.** Yetkili kaynak Maven POM:
`acra-core-5.14.2.pom` → `<licenses><license><name>Apache-2.0`. Apache-2.0 GPL-3.0 ile
uyumludur (tek yön), yani **lisans engel değil**. Bu düzeltme önemli: karar lisans yüzünden
değil, **tasarım** yüzünden veriliyor.

| Özellik | Durum |
|---|---|
| Son sürüm | **5.14.2**, 2026-10-01 (`acra-5.14.2` tag) |
| Maven Central | `acra-core-5.14.2.aar` = **294 307 bayt** (≈287 KB, R8 öncesi) |
| `targetSdk 36` desteği | **(doğrulanmadı)** — ACRA'nın kendi `compileSdk`'ını bu turda okuyamadım (yanlış dosya yolları 404). NewPipe'ın `compileSdk 36` ile 5.14.2 pinlemesi bir varlık kanıtıdır, *destek beyanı* değil |
| Göndericiler | HTTP (`acra-http`), WebDAV (`acra-http`), e-posta, dialog, notification, **ve hiçbiri** (kendi `ReportSender`) |
| Alan seçimi | `@AcraCore(reportContent = [...])` / `CoreConfigurationBuilder`; `ReportField` enum'ı ile |
| Redaksiyon kancası | `reportContent` **whitelist**; ayrıca `ReportField.custom` + `ReportSender` içinde serbest dönüşüm |
| Rıza | `@AcraDialog`/`reportDialog`, `resDialogText`, `mode = TOAST\|DIALOG\|NOTIFICATION` |
| Biçim | `reportFormat`: JSON / FORM / STRING_XML / STRING_JSON |
| Çevrimdışı | Rapor `filesDir`'e yazılır, `ReportRetry` ile ağ gelince denenir |

**Neden yine de hayır — üç somut sebep:**

1. **Fail-open alan modeli.** ACRA bir *toplama* çerçevesidir: varsayılan küme geniştir
   (cihaz kimliği benzeri alanlar, logcat, SharedPreferences, thread detayları — *hangi*
   alanların varsayılan olduğu bu turda **doğrulanmadı**). `reportContent` ile daraltmak
   güvenli *olabilir*, ama güvenlik "listeye eklemeyi unutmadığın her alan" varsayımına
   bağlı kalır. Çocuk verisi taşıyan uygulamada bu ters yön. Bizim kural fail-closed:
   **alan listeye yazılmadıkça rapora girmez**, "listeden çıkarılmadıkça girer" değil.
2. **Gönderme altyapısı bedava gelmiyor.** `acra-http` eklemesek bile API yüzeyi bir
   gönderici mimarisidir; ileride "sadece bir URL" eklemek tek satırlık bir değişiklik olur.
   Bir özelliği yasaklamanın en iyi yolu onu **imkânsız** kılmaktır (ADR-0001'in ruhu).
3. **Maliyet/fayda.** NewPipe'nin deneyimi gösteriyor ki ACRA'dan aldığımız tek şey
   "yakala + dosyaya yaz". Bu, Flow'da 250 satırda ve **test edilmiş** hâlde duruyor;
   bunun karşılığında 287 KB AAR + bir framework'ün davranışını öğrenme yükü olur.

`acra-core`'un `ReportField` modeli ve `AcraReportSender` fikri **kopyalanır** (NewPipe'ın
Apache-2.0 kodu değil, fikri; Flow'un GPL-3 kodundan zaten var).

---

## 3. Sentry SDK ve GlitchTip

### Sentry Android SDK

| Ölçü | Değer |
|---|---|
| Son sürüm | `8.68.0`, 2026-12-10 |
| Lisans | **MIT** (`getsentry/sentry-java` repo `spdx_id`) — GPL-3 ile uyumlu, engel değil |
| `sendDefaultPii` varsayılanı | **`false`** — `SentryOptions.java:356` (bu turda okundu) |
| Breadcrumb varsayılanı | **açık** — *(doğrulanmadı: `Options.java`'da ilgili satırı grep'leyemedim; Sentry belgelerine göre varsayılan açık, orta-yüksek güven)* |
| Varsayılan olarak toplanan | cihaz/OS/uygulama bağlamı, etkinlik yaşam döngüsü breadcrumb'ları, HTTP istek breadcrumb'ları, thread/stack |
| Çevrimdışı | olayları **diskte kuyruklar**, ağ gelince **gönderir** |

**Kritik ayrım:** `sendDefaultPii=false` "hiçbir kişisel bilgi gitmez" **demek değildir**.
Sentry'de PII bayrağı e-posta/IP/kullanıcı kimliği gibi *tanımlayıcıları* kapatır; **cihaz
bağlamı ve breadcrumb'lar gitmeye devam eder** (*doğrulanmadı ama belgelerle tutarlı*).
Bizim için öldürücü olan tam bu: HTTP breadcrumb'ında **tam URL** bulunur, URL'de
`googlevideo.com` adresi + video parametreleri bulunur → **video kimliği** bulunur.
Orada "kimse yok" değil, "izlenen video kimliği var".

İkinci öldürücü: **disk kuyruğu + ağ gelince gönder.** Çevrimdışı çalışan bir uygulamada
bu, "hiçbir şey göndermiyoruz" cümlesini bir gün sessizce yalancı yapan tasarımdır. Çocuk
uçakta 40 dakika oynar, eve döner, 12 olay gider.

### GlitchTip

- MIT, kendi sunucunda çalıştırılabilen, Sentry protokolü konuşan sunucu. **Bizim için bir
  *istemci* seçeneği değil**: Sentry SDK'sını nereye göndereceğinin cevabı.
- Kaynak: "Burke Software and Consulting" (site 2026-12-14); repo araması 404 döndü, MIT
  iddiasını bu turda **doğrulayamadım (doğrulanmadı)**.
- **Kurulum maliyeti:** bir Postgres + web + worker + reverse proxy yığını, sürekli bakım,
  yamalar, TLS sertifikası, yedek. Yani "sunucu bileşeni yok" (spec §154) kuralının ihlali.
- Bir aile uygulaması için asıl sorun teknik değil, **güven cümlesi**: "verilerin cihazda
  kalıyor" → "verilerin *bizim* sunucumuzda duruyor". Çocuk verisi için bu cümleyi
  söylemeye değmez.

---

## 4. Yerel-only: `UncaughtExceptionHandler` + dosya + veli ihracı

**Sanatın bugünkü durumu** — Flow ve LibreTube'un gösterdiği, üç parçadan oluşuyor:

1. **Yakalama.** `Thread.setDefaultUncaughtExceptionHandler`, `Application.onCreate`'de.
   Kural: handler **asla fırlatmaz**, `finally { defaultHandler?.uncaughtException(...) }`
   ile normal çöküşü engellemez. (Flow bunu doğru yapıyor; LibreTube da.)
2. **Kalıcılık.** İki katman: (a) `commit()` ile küçük bir "son çökme" özeti — sonraki
   açılışta "geçen sefer çöktü" diyebilmek için; (b) `filesDir` altında büyümesi sınırlı
   bir günlük. `apply()` burada yanlış: süreç hemen ölüyor.
3. **Yararlılık.** Raporun *işe yaraması* uygulama sürümü + cihaz modeli + Android sürümü +
   istisna sınıfı + **uygulamanın kendi kodundaki ilk kare** üzerinden olur. Bir çökme
   raporunun %90 değeri şu cümledir: "`PlaylistQueueItemKt.QueueRow` satırında NPE, 2.2.5,
   Android 16". Flow `topStackFrames()` ile tam bunu üretiyor; `CrashSummaryTest` de
   ("the summary points at the first frame in Flow's own code") bunu sabitliyor.
4. **İhraç.** `FileProvider` + `ACTION_SEND` chooser, ya da pano. Kullanıcı hedefi seçer.
   Kimseye otomatik gitmez.

**Yerel-only'nin gerçek zayıflığı:** kullanıcı raporu **göndermezse** hata hiç düzelmez.
Bu bir gizlilik maliyeti değil, bir *veri toplama* maliyetidir ve bilinçli kabul edilir:
eytb bir aile uygulamasıdır, telemetri borcu yoktur.

---

## 5. Android'in kendi imkânı: `ApplicationExitInfo` (API 30+)

**Evet — kendi çökme sebeplerimizi hiçbir SDK ve hiçbir ağ olmadan okuyabiliriz.** Bu,
bu belgedeki en ucuz ve en az bilinen kazanç.

| Ne verir | Ne vermez |
|---|---|
| `getHistoricalProcessExitReasons()` → **son N çıkış** (spec: aynı paket için en fazla **64** kayıt — *doğrulanmadı*) | Çökme *anındaki* uygulama durumu (breadcrumb, ekran, bellek) |
| `getReason()`: `REASON_CRASH`, `REASON_CRASH_NATIVE`, `REASON_ANR`, `REASON_LOW_MEMORY`, `REASON_USER_REQUESTED`, `REASON_EXIT_SELF`, `REASON_INITIALIZATION_FAILURE`, `REASON_SIGNALED`, `REASON_OTHER` | Native çökme için okunabilir stack (tombstone okumak yetki ister) |
| `getTimestamp()`, `getStatus()`, `getDescription()`, `getImportance()` | Sebep kodunun ötesinde bağlam |
| `getTraceInputStream()` — **yalnız** `REASON_CRASH` / `REASON_CRASH_NATIVE` / `REASON_ANR` için; ANR'de thread dump | Her kayıtta trace yok; OEM'lerde boş dönebilir (*doğrulanmadı*) |
| `setProcessStateSummary(byte[])` → **sonraki** çıkış kaydında `getProcessStateSummary()` ile okunur; sınır **128 bayt** (*doğrulanmadı*) | Serbest metin değil, kısa etiket |

- **İzin gerekmez.** Kendi paketimizin çıkışları için `PACKAGE_USAGE_STATS` benzeri hiçbir
  şey istenmez; başka uygulamalarınki yetki ister, biz istemiyoruz.
- Handler'ın **kör noktasını** kapatır: native çökme, ANR, sistemin OOM kill'i — hiçbirinde
  bizim `uncaughtException`'ımız çalışmaz.
- `setProcessStateSummary("screen=player")` fikri bize tam uyar: sonraki açılışta "çöktüğü
  anda hangi ekrandaydı" sorusuna **kapalı enum** ile cevap verir. Serbest metin
  verilmediği sürece sızıntı **yapısal olarak imkânsız**.
- Sınır: minSdk 26 olduğu için API 30 öncesi cihazlarda `null` döner — handler yolu
  (Flow'un yaptığı) her sürümde çalışır. İki kaynak **birbirini tamamlar**, biri diğerinin
  yerine geçmez.

---

## 6. Çökme komşusu güvenli telemetri: `FailureKind` sayacı

`:playback/PlayerFailure.kt` zaten saf ve test edilmiş bir sınıflandırıcı taşıyor:
`FailureKind { NO_NETWORK, STREAM_UNRESOLVED, CODEC_UNSUPPORTED }` — üç değer, video
kimliği yok, kanal yok, serbest metin yok.

Veli ekranında tek satır: **"Bu hafta 3 kez kodek hatası"**. Bir çökme raporundan daha
fazla işe yarar, çünkü:
- çökme değil, **arıza**; çocuk siyah ekran görüp çıktığında uygulama ölmüyor, yani
  veri zaten elimizde;
- kardinalite 3 — kimseyi parmak izinden tanımlamaz;
- yerel sayaç, ağ yok, silinebilir.

**Ama bu, mevcut bir kararı değiştirir.** `PlayerFailure.kt`'nin KDoc'u açıkça şöyle diyor:
*"Oynatıcı hatası **geçmişe de denetim kaydına da yazılmaz**: bu bir kapı kararı değil,
cihazın o anki hâlidir. **Log satırı yeter.**"* Sayaç eklemek bu cümleyi yalancı yapar.
Bu yüzden ticket, sayacı eklerken **o yorumu da** güncellemek zorunda — sessiz çelişki
bırakmak, bu repoda bir bug sayılır.

---

## 7. Karşılaştırma

| | **ACRA** | **Sentry SDK** | **GlitchTip** | **Yerel-only** | **ApplicationExitInfo** | **Statüko (hiçbir şey)** |
|---|---|---|---|---|---|---|
| **Lisans** | Apache-2.0 (POM; *spec'in "GPL-3.0" varsayımı yanlış*) — uyumlu | MIT — uyumlu | MIT *(doğrulanmadı)* | yok (kendi kodumuz) | Android platformu | — |
| **Veri nereye gider** | Yapılandırdığın göndericiye; bizde **hiçbir yere** (gönderici yok) | Sentry/GlitchTip sunucusuna, **çevrimdışıyken diskte kuyruğa girip sonra** | Senin sunucuna (Postgres + web + worker) | `filesDir`, **cihazda** | Sistemde, **cihazda** | Hiçbir yere |
| **Çevrimdışı** | ✅ dosyaya yazar, `ReportRetry` ağ bekler | ⚠️ yazar **ve sonra gönderir** | ❌ sunucu gerekir | ✅ tam | ✅ tam | ✅ |
| **Çocuk verisi riski** | **Yüksek** — geniş varsayılan alan kümesi, fail-open; `request` benzeri alanlar URL taşır | **Yüksek** — HTTP breadcrumb'ında tam URL → video kimliği; cihaz bağlamı | Yüksek (SDK'nın riski + sunucuda saklama) | **Düşük** — whitelist + modül sınırı ile yapısal | **Düşük** — yalnız sebep kodu + kendi 128 baytlık enum'umuz | Yok |
| **Bakım maliyeti** | Framework sürümü + alan listesi denetimi | SDK + SDK'nın "sessizce ne topladığı" denetimi | **+ sunucu işletimi** (yama, TLS, yedek) | ~350 satır, Flow'dan kopya, JVM testli | ~120 satır, izin yok | 0 (ama kör) |
| **APK boyutu** | +287 KB AAR (R8 öncesi) | +~1 MB *(doğrulanmadı)* | 0 (istemci) | **~0** (bağımlılık yok) | 0 | 0 |
| **Karar** | ❌ **hayır** — fail-open alan modeli; ihtiyacımız olan kısmı zaten 250 satırda var | ❌ **hayır** — breadcrumb + disk kuyruğu, gizlilik iddiasını yapısal değil sözel kılar | ❌ **hayır** — sunucu bileşeni yasak (spec §154) | ✅ **EVET** — ana mekanizma | ✅ **EVET** — ikinci, bağımsız kaynak | ⚠️ taban çizgisi, tavan değil |

---

## 8. Önerilen tasarım

Yeni bir Gradle modülü: **`:crash`** — Android'siz, **`annotationProcessor`/`implementation`
olarak `:policy`, `:gate`, `:lists`, `:data-index`'e bağımlı DEĞİL**. `:app` ona bağımlıdır,
tersi değil. Bu tek cümle, bu belgenin geri kalanından daha önemli: **çocuk verisini tutan
tipleri `:crash` göremez, çünkü classpath'inde yoktur.** Sızıntı bir inceleme sorusu değil,
bir derleme hatası olur.

### 8.1 Toplanan — tam alan listesi (whitelist)

```
crashId          8 hane hex: sha256(exceptionClass + ilk uygulama karesi)[0..8)   ← kimlik DEĞİL, tekrar tespiti
time             ISO-8601 duvar saati (bütçe saati değil; saat sıçraması burada zararsız)
app.versionName  BuildConfig.VERSION_NAME
app.versionCode  BuildConfig.VERSION_CODE
app.buildType    BuildConfig.BUILD_TYPE          ("release" | "debug")
android.sdkInt   Build.VERSION.SDK_INT
android.release  Build.VERSION.RELEASE
device.model     Build.MODEL
device.maker     Build.MANUFACTURER
device.abi       Build.SUPPORTED_ABIS[0]          (±kodek hataları için)
thread.name      çöken thread, 48 karakterde kesik
exception.class  FQCN
exception.message REDAKTE edilmiş (§8.4), 200 karakterde kesik
stack            40 kare, sonra "… N more"; yalnız çöken thread
cause[]          en fazla 8 derinlik: {class, redakte edilmiş message}
oom              true|false (cause zincirinde OutOfMemoryError var mı)
heap.usedMb      / heap.maxMb
exit.reason      ApplicationExitInfo.getReason() adı        (varsa)
exit.status      getStatus()                                 (varsa)
exit.description getDescription(), 120 karakterde kesik      (varsa)
exit.screen      setProcessStateSummary ile yazdığımız enum  (varsa)
```

Bilinçli bir yokluk: **`installId` yok, `sessionId` yok, kullanıcı kimliği yok.** Tekrar
tespiti `crashId` ile yapılır; `crashId` iki farklı cihazda aynı çökme için **aynı** değeri
üretir (bu iyi: "bu sürümde herkes çöküyor" bilgisi kimseyi işaretlemeden gelir).

### 8.2 Asla toplanmayan — yazılı liste, test ile korunur

- Kanal kimliği/adi, **allowlist'in herhangi bir temsili**
- Video kimliği/başlığı, süre, bırakılan yer, **izleme geçmişi** satırları
- Oynatma listesi adı/içeriği, arama sorgusu
- Günlük bütçe değerleri, program penceresi, denetim kaydı satırları
- PIN tuzu/hash'i, `ParentSession` durumu, kilit sayaçları
- Herhangi bir URL, host, sorgu dizesi, `sig=`/`expire=`/`pot=` parametresi
- SharedPreferences/DataStore/SQLite dökümü, `Log`/logcat tamponu
- Dosya yolları (`/data/data/dev.eytb/files/...` dâhil)
- Kurulu uygulama listesi, reklam kimliği, IMEI/serial, MAC, SSID, konum, kişiler
- `:data-extractor`'dan gelen **istisna mesajları** — yerine `<message withheld: extractor>`

### 8.3 Onay ve sahiplik

- **Onaylayan velidir, PIN arkasında.** Çocuk ekranında çökme kaydı diye bir şey **yoktur**;
  çökme sonrası çocuk yalnız normal "tekrar aç" akışını görür.
- Varsayılan: **kayıt tutulur** (uçuştaki sorunları görebilmek için), **hiçbir yere
  gönderilmez**, **yalnız son 3 çökme** saklanır.
- Veli ekranında yeni bölüm: **"Tanılama"** → son 3 kayıt, her biri *redakte edilmiş hâliyle*
  önizlenir (göndermeden önce ne gideceğini görür — NewPipe'ın rıza diyaloğunun daha iyi
  hâli), tek düğme **Paylaş**, tek düğme **Sil**.
- Veli "çökme kaydı tutma" anahtarını kapatabilir → yalnız `ApplicationExitInfo` sebep
  kodları kalır (trace yok, mesaj yok). **Bu anahtar kapatıldığında spec §39 harfi harfine
  doğru olur.**

### 8.4 Redaksiyon — zor kısım

Sızıntı **niyetle** değil, **yan etkiyle** olur. Adlandırılmış yüzeyler:

| # | Sızıntı yüzeyi | Nasıl sızar (somut) | Karşı önlem |
|---|---|---|---|
| 1 | `exception.message` | `HttpURLConnection` fırlattığı `IOException`/`ProtocolException` **tam URL'i mesaja koyar**: `https://…googlevideo.com/videoplayback?…&id=o-Ax7…&sig=…`. Video kimliği ve imza mesajın içinde. | Tüm `\w+://\S+` → `<url>`. Sonra `[?&](sig\|expire\|pot\|id\|itag\|n)=[^&\s]*` → `$1=<redacted>`. Test: gerçek biçimli URL ile. |
| 2 | `PlayerFailure.detail` | **Temiz** — `"errorCode=NAME(int) http=int"`. | Ham Media3 `PlaybackException.message`'ı **hiç kullanılmaz**; yalnız `detail` raporlanır. `PlayerFailure.kt`'nin "teknik metin yalnız loga" kuralı burada da geçerli. |
| 3 | Extractor istisnaları | `YoutubeParserException`/`ExtractionException` mesajı bazen video kimliğini ya da JSON parçası taşır. | `:data-extractor` paketinden gelen mesajlar **tamamen** yerine `<message withheld: extractor>`; yalnız sınıf adı + `stage` etiketi. |
| 4 | Breadcrumb `detail` (Flow'un serbest metni) | Bir çağıran `recordPhase("video", videoTitle)` yazarsa hiçbir şey engellemez. | `detail` **kapalı enum**: `phase` adı + sayaç. Serbest metin `String` parametresi API'de **yok**. |
| 5 | SharedPreferences dökümü | ACRA/Sentry tarzı "state ekle" kolektörleri bunu tam olarak yapar. | `:crash` modülü prefs/SQLite/DataStore'a **erişemez** (bağımlılık yok). `ApplicationExitInfo`'nun trace'i de aynı redaktörden ve 16 KB kesme sınırından geçer. |
| 6 | Thread adları | Thread'e video kimliği koyan bir çağrı olursa ANR dump'ında görünür. | Kural: thread adları sabit (`"eytb-io"` gibi). Denetim: `grep -rn "Thread(" | …` — ticket 73'ün bir maddesi. |
| 7 | Flow'un issue URL'i | `&logs=<çökme metni>` — log bir **URL'in içine** girer; aracılar/proxy'ler sorgu dizelerini kaydeder. | **Kopyalanmaz.** İhraç `ACTION_SEND`/pano; URL yok. |

**"Redakte edildi" nasıl *kanıtlanır* — test edilemeyen redaksiyon redaksiyon değildir:**

1. **Sentinel testi (birim).** Test, sahte dünyayı gerçek değerlerle doldurur:
   allowlist'e `KANAL-SENTINEL-7f3a`, geçmişe `VIDEO-SENTINEL-9c1b`, aramaya `QUERY-SENTINEL-1e`,
   PIN tuzuna `SALT-SENTINEL-44` yazılır. Sonra *kasıtlı* bir çökme üretilir: mesajı
   `https://…googlevideo.com/videoplayback?expire=1&id=VIDEO-SENTINEL-9c1b&sig=x` olsun.
   Doğrulama iki yönlü:
   - `report.none { it.contains(SENTINEL) }` — dördü için de;
   - **ve** `report.contains("java.io.IOException")` + en az bir kare var — yani redaktör
     raporu çöpe çevirmedi. (Yalnız birinci yönü sınayan test, "her şeyi sil" çözümünü
     geçirir; bu tuzağa düşmemek için ikinci yön zorunlu.)
2. **Metamorfik test.** 50 farklı sentinel gömülü mesaj üretilir (rastgele sırada, büyük/küçük
   harf, `%2F` kodlaması, satır sonu içinde) → hiçbirinde sentinel sızmaz. Kodlama sızıntısı
   (`URLEncoder`/`toString`) burada yakalanır.
3. **Derleme sınırı testi.** `:crash`'in `build.gradle.kts`'inde `:policy`/`:lists` yok; yani
   `ChannelId`, `VideoId`, `Allowlist` tipleri derlenemez. CI'de `grep` ile de denetlenir.
4. **Cihazda kanıt (tap değil, köprü).** `op crash test` debug operasyonu sentinel'li sahte bir
   çökme yazsın; sonra
   `adb shell grep -c SENTINEL /data/data/dev.eytb/files/crash/*.txt` → **0**.
   AGENTS.md'nin istediği kanıt şekli budur: sayısal, tap'siz, tekrarlanabilir.

### 8.5 Çevrimdışı davranış

- **Hiçbir ağ çağrısı yok.** `:crash` modülünde `INTERNET` izni, OkHttp, WorkManager,
  coroutine dispatcher yok. Bayt cihazdan çıkmıyor, dolayısıyla "çevrimdışıyken ne olur"
  sorusunun cevabı: **internetliyken ne oluyorsa aynısı**.
- Çökme anında tek bir **sınırlı, senkron** yazma (`commit()`, ~10 ms) ve `finally` ile
  normal çöküş. Handler'ın içindeki her istisna yutulur (handler fırlatırsa sonsuz döngü olur).
- Kilit/yazma: `FileOutputStream` + `close` `use{}` içinde; ana thread'de dosya işlemi
  yalnız bu yolda kabul edilir (süreç zaten ölüyor).

### 8.6 Çökme döngüsü — aynı çökme 100× diski doldurmasın

| Kural | Değer |
|---|---|
| Dosya başına | `crash/<crashId>.txt` — **parmak izi başına tek dosya** |
| Aynı çökme tekrarı | Başlıktaki sayaç `×N` artar, tarih güncellenir, gövde **yeniden yazılmaz** |
| En fazla dosya | **3** (`crashId`'ye göre en son görülen) |
| Dosya başına tavan | **64 KB** (trace 40 kare + kesikler; tipik dosya ~3–6 KB) |
| Dizin tavanı | **192 KB** sabit |
| Taşma | En eski `mtime` silinir — sessiz budama, veli ekranında "N kayıt, son biri …" |
| 100× aynı çökme sonucu | **1 dosya, ~2 KB, başlıkta `×100`** |

Flow'un yaklaşımından farkı: Flow 500 KB'lık **tek** günlüğü döndürür (`×N` yok) — bir
çökme döngüsünde 500 KB yazıp `.old`'a iter ve **aynı çökmeyi 100 kez** saklar. Parmak izi
başına tek dosya, hem disk hem okunabilirlik açısından daha iyi.

Ek: açılışta aynı `crashId` 10 dakika içinde 3+ kez görülürse veli ekranında tek satır
bilgi: *"Uygulama tekrar tekrar çöküyor (3 kez, kodek)."* Otomatik "safe mode" **yok** —
kapsam dışı, ve yanlış bir şeyi yanlış sebeple düzeltir.

### 8.7 Dosya boyutu ve dışa aktarma

- Tipik rapor **3–6 KB** insan-okur metin (JSON değil: veli okuyabilmeli, yapıştırabilmeli).
- Dışa aktarma: `FileProvider` (`dev.eytb.files.crash`) + `ACTION_SEND` (`text/plain`)
  chooser; alternatif "Panoya kopyala". Hedefi **kullanıcı** seçer. Otomatik hiçbir yol yok.
- Kayıt **silinebilir**: tek düğme, `crash/` dizini boşaltılır. Denetim kaydı gibi
  (`DenialLog`) velinin malıdır; çocuk **göremez**, silemez.

---

## 9. Spec çelişkisi ve ADR önerisi

spec §39: *"…uygulamanın hiç analytics, **çökme raporlama** veya hesap içermemesini
istiyorum; böylece gizlilik iddiası yapısal olarak doğru olur."*
spec §114: *"hesap yok, giriş yok, analytics yok, **çökme raporlama yok**, reklam yok."*

Bu tasarım §114'ü **ihlal etmez**, ama §114'ün "çökme raporlama" kelimesini
**tanımlamak** zorunda. Öneri — ADR-0007 (bir cümle):

> **"Raporlama" = verinin cihazdan kendiliğinden çıkması.** eytb hiçbir koşulda çökme
> verisini kendiliğinden göndermez; yerel, sınırlı, redakte edilmiş bir kayıt tutabilir ve
> onu **yalnız veli** bir PIN arkasından, kendi seçtiği hedefe aktarır. Bu tanımla §39 ve
> §114 harfi harfine doğru kalır; tanım olmadan "çökme raporlama yok" cümlesi, kodu
> değil yalnızca bugünkü davranışı anlatır.

Alternatif (dürüstçe): **statüko.** Hiçbir şey eklenmezse spec olduğu gibi kalır ve hiçbir
risk alınmaz — ama bir veli "son sürüm siyah ekran veriyor" dediğinde yapılabilecek tek şey
tahmin etmek olur. Bu belge statükoyu **taban** kabul ediyor, tavan değil.

---

## 10. Ticket önerileri

Numaralar `.scratch/eytb-v1/issues/` son kaydından (72) devam ediyor.

### Ticket 73 — `:crash` modülü: whitelist rapor modeli + redaktör (JVM)

**Kabul:**
- `:crash` `build.gradle.kts`'inde `:policy`, `:gate`, `:lists`, `:data-index` bağımlılığı
  **yok**; `ChannelId`/`VideoId`/`Allowlist` derlenemez (CI'de `grep` denetimi de var).
- `CrashReport` data class'ı §8.1'deki alanların **tam olarak** o kümesi; fazlası derlenmez.
- Redaktör: `<url>`, `sig/expire/pot/id/itag/n=<redacted>`, extractor mesajı susturulur.
- Testler: (a) 4 sentinel sızmıyor; (b) rapor hâlâ istisna sınıfını ve en az bir kareyi
  taşıyor; (c) 50 metamorfik vaka; (d) `PlayerFailure.detail` biçimi olduğu gibi geçiyor.
- **Doğrulama:** `./gradlew :crash:test` — cihaz gerekmez (AGENTS.md'nin "Android'siz test"
  sütununa uyar).

### Ticket 74 — Yerel yazıcı, parmak izi dedupe, boyut tavanı

**Kabul:**
- `Thread.setDefaultUncaughtExceptionHandler`, `Application.onCreate`'de, çift kurulum korumalı.
- `uncaughtException` **fırlatmaz**; `finally` ile varsayılan handler çağrılır (uygulama
  yine çöker — davranış değişmez, ADR ruhu: mevcut yolu bozmuyoruz).
- `crashId` başına tek dosya, `×N` sayacı, 3 dosya / 64 KB / 192 KB tavanları.
- **Doğrulama (cihaz):** `op crash repeat 100` → `adb shell ls -l files/crash/` **1 dosya**,
  `adb shell head -1 …` içinde `×100`; `adb shell du -sk files/crash/` < 192.
  (Tap yok; `state.json` + `cat` — AGENTS.md'nin kanıt kuralı.)

### Ticket 75 — `ApplicationExitInfo` köprüsü

**Kabul:**
- Açılışta `getHistoricalProcessExitReasons` (API 30+) okunur; `REASON_CRASH`,
  `REASON_CRASH_NATIVE`, `REASON_ANR`, `REASON_LOW_MEMORY` eşlenir.
- Handler'ın yazdığı kayıtla **çakışma** varsa (`crashId`/zaman) tek satırda birleştirilir;
  yoksa (native çökme) stub satır yazılır.
- `setProcessStateSummary("screen=<enum>")` — yalnız kapalı enum, serbest metin yok.
- `traceInputStream` aynı redaktörden geçer, 16 KB'de kesilir.
- Manifest'te **yeni izin yok** (kanıt: `aapt2 dump permissions` çıktısı ticket'a yapıştırılır).
- **Doğrulama (cihaz):** `op crash native` (veya `Runtime.getRuntime().halt(1)`) sonrası
  yeniden aç → `op crash dump` içinde `exit.reason=REASON_*` görünür.

### Ticket 76 — Veli ekranı "Tanılama" bölümü

**Kabul:**
- Yalnız `ParentSession` açıkken görünür; PIN'siz hiçbir çökme metni render edilmez.
- Liste → önizleme (redakte edilmiş hâli, gönderilecek metnin **aynısı**) → Paylaş
  (`FileProvider` + `ACTION_SEND`) / Kopyala / **Sil**.
- "Çökme kaydı tut" anahtarı: kapalıyken yalnız `exit.reason` satırları kalır.
- Çocuk tarafında `dev.eytb` hiçbir ekranında çökme kaydına giriş yok (tasarım gereği
  hiç yok; test: `İzle/Geçmiş/Listeler` sekmelerinde `crash` dizesi render edilmiyor).
- **Doğrulama (cihaz):** `op ui` ile PIN'siz ekranda "Tanılama" düğümü **yok**; PIN sonrası
  `var`; sil sonrası `adb shell ls files/crash/` boş.

### Ticket 77 — `FailureKind` yerel sayacı + `PlayerFailure` yorumunun düzeltilmesi

**Kabul:**
- Haftalık sayaç: `{NO_NETWORK, STREAM_UNRESOLVED, CODEC_UNSUPPORTED}` + en sık
  `PlaybackException` kodu (int, Media3 sabiti). Video/kanal kimliği **yok**.
- Veli ekranında tek satır: "Bu hafta 3 kez kodek hatası"; sayfada "sil" var.
- `PlayerFailure.kt` KDoc'undaki "log satırı yeter / hiçbir yere yazılmaz" cümlesi
  güncellenir (ticket metnine atıf ile) — **sessiz çelişki bırakılmaz**.
- **Doğrulama:** saf sayaç JVM testi; cihazda `op playback fail codec` → `state.json`'da
  sayaç +1, `History` tablosunda **değişiklik yok**.

---

## 11. Doğrulanmamış / sınırlar

- **ACRA'nın `targetSdk 36` desteği** ve **varsayılan `ReportField` kümesinin tam içeriği**
  bu turda okunmadı (`raw.githubusercontent.com/ACRA/acra/main/{LICENSE,build.gradle,…}`
  404; GitHub API kotası doldu). 5.14.2'nin NewPipe'ta `compileSdk 36` ile kullanılması
  bir varlık kanıtıdır, destek beyanı değil.
- **Sentry breadcrumb'larının varsayılan açık olduğu** bu turda kaynak koddan doğrulanamadı
  (`Options.java` grep'i boş döndü); belgelere dayalı, orta-yüksek güven.
- **Sentry Android SDK'nın APK'ya eklediği boyut** (~1 MB) ölçülmedi.
- **GlitchTip lisansı (MIT)** ve işletim kaynak gereksinimleri (RAM/CPU) doğrulanamadı;
  site "Burke Software and Consulting" diyor, repo araması 404 döndü.
- **`ApplicationExitInfo` ayrıntıları** (64 kayıt sınırı, 128 baytlık
  `setProcessStateSummary` tavanı, `getTraceInputStream`'in hangi sebep kodlarında dolu
  geldiği) bu turda `developer.android.com`'dan açılmadı — platform API belleğinden
  yazıldı. Ticket 75 bunları cihazda doğrulamak zorunda; **doğrulanmadan koda girmemeli**.
- **OEM davranışı**: bazı üreticiler `getHistoricalProcessExitReasons` için trace
  döndürmüyor olabilir; `exit.description` alanının içeriği üreticiye göre değişir. Kod
  her iki alanı da **opsiyonel** kabul etmeli.
- **`:app`'in mevcut hata yolları** (ör. `EytbPlayerScreen`, oturum bağlantısı hataları)
  satır satır taranmadı; ticket 73'ün sentinel testine hangi yolların dâhil edileceği
  uygulama sırasında çıkarılmalı.
- **Thread adlarında video kimliği** olup olmadığı denetlenmedi (sızıntı yüzeyi #6) —
  ticket 73'ün bir maddesi olarak açık bırakıldı.

---

## 12. Kaynaklar

**Yerel (okunan dosyalar)**

| Depo | Commit | Dosyalar |
|---|---|---|
| `references/newpipe` | `a3e8fde` (2026-12-07) | `gradle/libs.versions.toml`, `app/build.gradle.kts`, `App.kt`, `error/ErrorActivity.kt`, `error/ErrorInfo.kt`, `error/AcraReportSender.java` |
| `references/libretube` | `21f3528` (2026-11-28) | `LibreTubeApp.kt`, `util/ExceptionHandler.kt` |
| `references/flow` | `1ee128f` (2026-12-11) | `utils/FlowCrashHandler.kt`, `utils/FlowCrashReportFormatter.kt`, `ui/screens/crash/CrashReportScreen.kt`, `ui/startup/FlowRoot.kt`, `app/src/test/…/CrashSummaryTest.kt` |
| `eytb` | bu ağaç | `.scratch/eytb-v1/spec.md` §39/§114/§154, `AGENTS.md`, `GLOSSARY.md`, `docs/adr/0001-*`, `:playback/PlayerFailure.kt`, `app/DenialLog.kt` |

**Dış (2026-12-14'te çekildi)**

- `https://repo1.maven.org/maven2/ch/acra/acra-core/5.14.2/acra-core-5.14.2.pom` — lisans
  `Apache-2.0`
- `https://repo1.maven.org/maven2/ch/acra/acra-core/5.14.2/acra-core-5.14.2.aar` —
  `content-length: 294307`
- `https://api.github.com/repos/ACRA/acra/releases/latest` — `acra-5.14.2`, 2026-10-01
- `https://api.github.com/repos/getsentry/sentry-java/releases/latest` — `8.68.0`, 2026-12-10
- `https://raw.githubusercontent.com/getsentry/sentry-java/main/sentry/src/main/java/io/sentry/SentryOptions.java`
  — satır 356: `private boolean sendDefaultPii = false;`
- `https://api.github.com/repos/getsentry/sentry-java` — `spdx_id: MIT`
- `https://glitchtip.com/documentation` — kendi sunucunda barındırma bölümü; "Burke Software
  and Consulting"
