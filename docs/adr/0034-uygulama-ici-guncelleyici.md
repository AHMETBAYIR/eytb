# Elle tetiklenen uygulama içi güncelleyici

## Bağlam

Ticket 81 ve ADR-0014, ebeveyn ekranındaki **"Güncellemeleri denetle"** düğmesinin
`https://github.com/AHMETBAYIR/eytb/releases` sayfasını yalnız harici tarayıcıda açmasını ve
uygulamada güncelleme ağ kodu bulunmamasını söylüyordu. Ürün sahibi bunu açıkça değiştirdi:
güncelleme **elle, ebeveyn tetikli ve uygulama içinde** yapılmalı. Bu ADR, ADR-0014'ün
"Uygulamada güncelleme ağ kodu yoktur" kuralını yürürlükten kaldırır; dağıtım/gizlilik
kararlarının geri kalanı geçerlidir.

16 Aralık'ta ürün sahibi iki karar daha aldı: güncellemelerin **günde bir** denetlenmesi ve
yeni sürümde **popup** gösterilmesi (aşağıdaki "Ek") ile kodek önceliği (ayrı ADR: ADR-0035).

Yayın biçimi `tools/release.sh` ile sabittir: GitHub Releases üzerinde `AHMETBAYIR/eytb`
deposunda `vX.Y.Z` etiketi ve `eytb-X.Y.Z.apk` + `SHA256SUMS` varlıkları; `SHA256SUMS`
satırları `<sha256>  <assetname>` biçimindedir.

## Karar

- **Elle denetim + günde bir otomatik denetim.** Ebeveyn ekranındaki (PIN arkasındaki) karttaki
  "Güncellemeleri denetle" düğmesi sabit
  `https://api.github.com/repos/AHMETBAYIR/eytb/releases/latest` adresine tek GET atar
  (`Accept: application/vnd.github+json`, `X-GitHub-Api-Version: 2022-11-28`,
  `User-Agent: eytb/<mevcut sürüm>`). İstek `container.fetcher` üzerinden gider; böylece
  uygulamanın diğer ağ katları (debug `Offline` bayrağı, zaman sayacı) aynen geçerlidir.
  Zamanlanmış iş, işçi (WorkManager/JobScheduler/AlarmManager) veya arka plan bileşeni
  **yoktur**; otomatik olan yalnız "Ek"teki **günde bir** denetimdir ve yalnız uygulama
  ön plandayken çalışır.
- **İndirme ancak kullanıcı dokunuşuyla.** Yeni sürüm varsa kart "Yeni sürüm: X (mevcut: Y)"
  ve kısa sürüm notunu gösterir; "İndir ve kur"a basılmadan hiçbir dosya indirilmez.
- **Adres izin listesi.** GitHub API JSON'undan gelen varlık adresleri dahil her indirme
  adresi `https` + host tam `github.com` + yol
  `/AHMETBAYIR/eytb/releases/download/…` olmalıdır; başka depo, http, kullanıcı bilgisi,
  sorgu/parça veya `..` reddedilir. Kurulum akışı yalnız `eytb-<sürüm>.apk` (yoksa tek
  `.apk` varlığı) ve zorunlu `SHA256SUMS` varlığıyla çalışır; `draft`/`prerelease` yayınlar
  güvenle reddedilir.
- **Bütünlük ve kimlik doğrulaması.** `SHA256SUMS` `fetcher` ile alınır, APK akışı 16 KB
  tamponla `HttpURLConnection` üzerinden (20 sn bağlanma / 60 sn okuma, yönlendirme,
  `Accept-Encoding: identity`, `User-Agent`, 150 MB güvenlik tavanı) indirilirken SHA-256
  hesaplanır. Özet `SHA256SUMS` ile sabit zamanlıya yakın karşılaştırılır; ayrıca
  `PackageManager.getPackageArchiveInfo` ile APK'nın paket adı ve imza sertifikası SHA-256'sı
  yüklü uygulamayla karşılaştırılır (API 28+ `GET_SIGNING_CERTIFICATES`, API 26–27
  `GET_SIGNATURES`). Uyuşmazlıkta geçici dosya silinir, kurulum yapılmaz. Geçici dosya
  doğrulamadan sonra `filesDir/updates/eytb-<sürüm>.apk` adına atomik taşınır; eski
  güncelleme dosyaları temizlenir.
- **Kurulum sistem onayına devredilir.** Uygulama sessiz kurulum yapmaz. Manifest'te
  `REQUEST_INSTALL_PACKAGES` vardır; `canRequestPackageInstalls()` yoksa kart
  "Bilinmeyen kaynaklardan kurulum izni gerekli" der ve
  `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` (paket URI'si; olmazsa uygulama ayrıntıları)
  ekranını açar. İzin verilince indirilen APK, yalnız `updates/` dizinini açan ikinci bir
  `FileProvider` yetkisi (`${applicationId}.files.updates`, `res/xml/update_paths.xml`,
  `exported="false"`, `grantUriPermissions="true"`) ve `FLAG_GRANT_READ_URI_PERMISSION` ile
  `ACTION_VIEW` + `application/vnd.android.package-archive` niyetiyle sistem kurulum
  ekranına verilir. Çökme/tanılama provider'ı (`files.crash`) değişmez.
  **Her `<provider>` ayrı sınıf olmalı** (0.12.1, `7f7feb2`): iki sağlayıcı aynı sınıfı
  (`androidx.core.content.FileProvider`) kullanınca Android kayıtları **tek**
  `ContentProviderRecord`'da birleştiriyor ve kurucu `SecurityException: The authority …
  does not match the one of the contentProvider` ile açılıyordu (0.11.0–0.12.0, cihazda
  ölçüldü). Güncelleme sağlayıcısı bu yüzden kendi alt sınıfıdır
  (`dev.eytb.UpdateFileProvider : FileProvider()`; çökme sağlayıcısı değişmez) ve kurulum
  niyeti `ClipData.newRawUri` taşır (URI izni çözücülere yayılsın diye). Bekçi:
  `AppUpdatesTest` (manifest + niyet).
- **Analitik yok.** Denetim/indirme sırasında yalnız GitHub'a gerekli HTTP başlıkları ve
  `User-Agent: eytb/<sürüm>` gider; başka telemetri, hesap, çerez veya sır yoktur.
- **Saf mantık ayrıdır.** Sürüm karşılaştırma, JSON ayrıştırma, adres izin listesi,
  `SHA256SUMS` çözümleme ve SHA-256 karşılaştırma `:app/UpdateLogic.kt` içinde Android'siz
  durur (`UpdateLogicTest`). Ağ/kurulum `:app/AppUpdates.kt`, arayüz `ParentScreen.kt`
  içindeki `UpdateCheckCard` yüzeyi (elle) ile `UpdatePrompt.kt`'teki günlük-denetim popup'ıdır ("Ek").

## Sınırlar ve sonuçlar

- GitHub Releases API kimliksiz saatte 60 istekle sınırlıdır; 403/429'da kart bunu Türkçe
  söyler ve kullanıcı sonra yeniden dener. İstek sınırı aşılırsa güncelleme denetimi
  çalışmaz; indirme bağlantısı ayrı olduğundan bu bir güvenlik sorunu değildir.
- Kullanıcı bilinmeyen kaynak iznini kendisi verir; izin akışı cihaz ayarlarına bağlıdır ve
  bu depoda cihaz üzerinde uçtan uca test edilmemiştir. Sistem kurulum ekranındaki son onay
  da kullanıcıdadır; uygulama onayı atlayamaz.
- Delta/fark güncellemesi, otomatik yeniden deneme, arka planda indirme veya yükseltme
  sonrası kendini yeniden başlatma yoktur. APK'nın tamamı indirilir; yalnız imzası
  yüklenen uygulamayla aynı olduğu için üzerine kurulabilir (aynı `applicationId`,
  `tools/release.sh` imza sertifikası).
- ADR-0014'teki "güncelleme kontrolü kullanıcıyı tarayıcıya çıkarır; uygulama kendiliğinden
  ağa çıkmaz" ifadesi bu kararla güncellenmiştir: kullanıcı düğmeye basınca sabit API'ye
  gider ve istenirse APK'yı indirir. 0.12.0'dan itibaren ("Ek") uygulama **günde bir** sabit
  API'ye kendiliğinden gider — yalnız uygulama açıkken; bu, "kendiliğinden ağa çıkmaz"
  kuralının **bilinçli tek istisnasıdır** ve ebeveyne kart metninde açıkça söylenir.

## Ek (2026-12-16): günlük otomatik denetim + popup

Ürün sahibi kararı (16 Aralık): güncellemeler **her gün** denetlenir ve yeni sürüm varsa
kullanıcıya **popup** gösterilir. Aynı gün alınan kodek önceliği kararı ayrı ADR'dedir: **ADR-0035**.

- **Günlük denetim** (`AppContainer.startDailyUpdateCheck`): uygulama açılışında ve her
  öne gelişte (`EytbApplication`: startup `Ready` + `ProcessLifecycleOwner.onStart`)
  çağrılır; saklanan son denetim günü (`ParentStore.KEY_UPDATE_CHECK_DAY`, politika yereli
  `YYYY-MM-DD`) bugünkü günden farklıysa arka plan iş parçacığında sabit GitHub Releases
  API'sine **tek** istek atar. Günde en fazla bir denetim; `Offline` bayrağı açıkken ağa
  çıkılmaz ve gün işaretlenmez. Arka plan bileşeni/zamanlanmış iş (WorkManager/JobScheduler/
  AlarmManager) **yoktur**; denetim yalnız uygulama öne geldiğinde çalışır.
- **Popup** (`UpdatePrompt.kt`, `EytbRoot`): denetim yeni sürüm bulduysa ve bugün popup
  gösterilmediyse (`ParentStore.KEY_UPDATE_PROMPT_DAY`) modal `AlertDialog` açılır. "Güncelle"
  izin kontrolünden sonra `downloadApk` (SHA-256 + imza doğrulaması) → `installApk` (sistem
  kurulum ekranı) akışını ilerleme ile yürütür; "Daha sonra" popup'ı kapatır. `pendingUpdate`
  Compose durumudur; `dismissUpdatePrompt` temizler.
- **PIN koşulu yoktur** (ürün sahibi, 16 Aralık denetimi: "sıkıntı yok"). Popup uygulamanın
  kökünde (`EytbRoot`) açılır — ebeveyn modu beklenmez; "Güncelle" indirme + sistem kurulum
  ekranını PIN'siz başlatır. Risk değerlendirmesi: kurulacak paket yalnız `SHA256SUMS` +
  imza sertifikası doğrulamasından geçmiş resmî eytb paketi olabilir; içerik kapısı,
  allowlist, bütçe ve pencere değişmez; son onay sistem kurulum ekranındadır. Ebeveyn
  ekranındaki elle kart (PIN arkası) aynen kalır.
- **Zamanlama**: gün hesabı `clock.policyLocalAt(now()).toLocalDate()` (bütçeyle aynı yerel
  gün) ile yapılır. Denetim başarısız olsa da gün işaretlenir (günde tek denetim ilkesi);
  ertesi gün yeniden denenir.
- **Manuel kart** (ebeveyn ekranındaki "Güncellemeleri denetle") aynen kalır.
- **Sınırlar**: cihazda popup/izin akışı uçtan uca test edilmedi (birim testler + kaynak
  düzeyi testler); uygulama hiç açılmazsa denetim de çalışmaz (arka plan zamanlayıcı yok).
- **Kurucu düzeltmesi (0.12.1, `7f7feb2`)**: 0.11.0–0.12.0 kurucu `SecurityException` ile
  açılıyordu; kural "Karar" bölümündeki FileProvider maddesindedir.
