# 11: Dağıtım ve güncelleme ritmi

**What to build:** Uygulama kurulabilir bir APK olarak çıkıyor ve extractor yükseltmesi tek satırlık, tekrarlanabilir bir işlem. Kırılma olduğunda canary haber veriyor, release elle acele edilmiyor.

**Blocked by:** 01 (canary), ve pratikte diğer ticket'lar olgunlaştıkça

**Status:** backlog — **ürün sahibi erteledi**, mekanizma hazır bekliyor.

**Yapıldı:** İmzalı APK artık üretilebiliyor ve imza kanıtlandı. `signing.gradle.kts` (repo
kökü) anahtarı ortamdan okur, yoksa release'i **imzasız** bırakıp tek satır loglar; yanlış
parola/alias ise build'i **düşürür**. Anahtar `~/.eytb-keys/eytb-release.jks` (depo dışında),
parolalar `~/.eytb-keys/passwords.env` (mode 600) + ürün sahibinin parola yöneticisi.
Sertifika SHA-256 `dba0b010…513b03`. Ayrıntı: `docs/release/signing.md`; runbook §2 iki yolu
(AGP ile tek adım / CI'nın imzasız APK'sını elle imzalama) anlatıyor. Lisans her yerde tam
olarak v3: metadata `GPL-3.0-only`, 48 kopya dosya başlığı düzeltildi, `NOTICE` eklendi.

- [x] İmzalı bir APK üretilebiliyor; sürüm numarası ve imza anahtarı belgeli- [ ] F-Droid metadata'sı hazır (açıklama, lisans GPL-3.0, ekran görüntüleri)
      — açıklama + lisans hazır; **ekran görüntüsü seti tek geçici görsel**
      (`fastlane/metadata/android/en-US/images/phoneScreenshots/1.png`). Setin
      genişletilmesi boş bir cihazda yapılmalı: referans telefonda başka bir uygulamanın
      PiP penceresi vardı ve F-Droid rastgele YouTube küçük resimlerini kabul etmiyor.
- [x] Kaynak, GPL-3.0 uyarınca yayınlanıyor; atıf ve lisans dosyası doğru
- [x] Extractor yükseltme adımları yazılı: sürümü değiştir, canary'yi çalıştır, duman testini yap
- [x] Canary kırmızıyken release yapılmıyor
- [x] Uygulama hiç analytics, çökme raporlama veya hesap içermiyor

## Comments

### 2026-12-13 — imza atıldı, kanıtlandı (bu oturum)

**Anahtar.** `$HOME/.eytb-keys/eytb-release.jks`, alias `eytb`, JKS (PKCS12 değil: iki ayrı
parola tutabilsin), RSA 4096, `SHA384withRSA`, 10000 gün → 2054-04-30. Sertifika
`CN=eytb, O=eytb, C=TR`. Depoya girmedi; `.gitignore` ayrıca `*.jks`/`*.keystore`/
`keystore.properties` reddediyor. Parolalar hiçbir dosyaya yazılmadı — `passwords.env`
yalnız yol ve değişken adlarını taşır, değerler `openssl rand -hex 24` ile üretilip aynı
dosyaya `umask 077` altında yazıldı.

**Build + imza.**

```
$ . ~/.eytb-keys/passwords.env && ./gradlew --stop && ./gradlew :app:assembleRelease
eytb: release signing ENABLED — keystore /data/data/com.termux/files/home/.eytb-keys/eytb-release.jks,
  alias 'eytb', certificate SHA-256 dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03
BUILD SUCCESSFUL

$ apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true

$ apksigner verify --print-certs …
V3.0 Signer: certificate SHA-256 digest: dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03

$ ./gradlew :app:signingReport   # bağımsız ikinci görüş, aynı parmak izi
SHA-256: DB:A0:B0:10:…:51:3B:03 · Valid until: Thursday, April 30, 2054
```

v1 yok, v2+v3 var: `minSdk 26` için doğru olan bu (AGP hizalama + imzayı kendisi yapıyor;
imzadan sonra `zipalign` çalıştırmak imza bloğunu siler, runbook §2.6).

**Atlanan yol da kanıtlandı:** ortamda parola yokken aynı komut
`app-release-unsigned.apk` üretiyor ve tek satır logluyor. **Tuzak:** Gradle daemon
kendisi başlatılırken alınan ortamı korur; parolayı export edip build ederseniz eski
daemon "SKIPPED" demeye devam eder → `./gradlew --stop`. Bu uyarı script'in log satırına
da yazıldı.

**Sürüm numarası.** `versionCode 1` / `versionName "0.1.0"`, `app/build.gradle.kts` içinde
literal (F-Droid dosyayı okur, kod çalıştırmaz). Bundan sonraki her release
`MAJOR*10000+MINOR*100+PATCH` formülünü izler (runbook §3.1).

**Lisans.** eytb tam olarak v3. `metadata/dev.eytb.yml` `GPL-3.0-only` (SPDX'te "yalnız v3"
karşılığı), fastlane açıklamaları (tr/en-US) "GPL-3.0", kopya dosyaların başlığı `eytb GPL-3.0`
(75 başlık, hepsi aynı), `docs/adr/0002`, `AGENTS.md`, spec, ATTRIBUTION aynı hizada.
`NOTICE` eklendi (GPLv3 §5-6: telif, lisans, tam kaynak, bundled bileşenler + uyarlanmış kod).
Yeni bir kopya dosya yok, yeni ATTRIBUTION satırı yok.

**Gizlilik kanıtı (release derlemesi üzerinde ölçüldü).** İzinler: INTERNET,
ACCESS_NETWORK_STATE, WAKE_LOCK, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK,
POST_NOTIFICATIONS + AndroidX'in kendi imza-seviyesi izni. `AD_ID`, `REQUEST_INSTALL_PACKAGES`,
depolama, hesap, konum izni **yok**. `releaseRuntimeClasspath` 702 satırında
firebase/crashlytics/play-services/sentry/analytics araması **boş**. Debug köprüsü release
APK'sında **yok** (4 dex dosyasında 0 eşleşme; aynı grep `app-debug.apk`'ta 31 eşleşme
buluyor, yani kontrol duyarlı). `allowBackup="false"`. Komutlar runbook §7'de.

**Testler.** 681 test, 0 hata: policy 49 · gate 47 · auth 18 · data-index 8 ·
data-extractor 21 · lists 21 · playback 172 · index-room 114 · download 200 · app 31.

**Cihaz (en fazla 2 açılış / 4 ekran görüntüsü kuralına uyuldu).** Kurulu sürüm açıldı,
`dump` ile sayısal durum alındı (profil "Deniz", allowlist 2 kanal: Baklava + jawed,
bütçe 60 dk, kalan 37 → ikinci dump'ta 36, pencere 07:00–22:00, `session.parentUnlocked:false`, denetim
kaydında bir `CHANNEL_NOT_ALLOWED` satırı). Bu ticket çalışma zamanı davranışı
değiştirmediği için yeniden kurulum yapılmadı; iş sonunda `am force-stop dev.eytb`.
Ekran görüntüsü sırasında cihazda **başka bir uygulamanın PiP penceresi** açıktı
(`io.github.aedev.flow`), bu yüzden yalnız profil seçimi ekranı temiz kaldı ve F-Droid
görseli ona kırpılarak üretildi. **Açık kalan tek şey bu:** feed/kanallar/oynatıcı/ebeveyn
görselleri boş bir cihazda çekilmeli — ayrıca F-Droid "rastgele YouTube küçük resmi"
istemiyor (`docs/research/ticket-11-distribution.md` §5), yani set zaten küratörlü olmalı.

**Ürün sahibinden bekleyenler (kod değil, gerçek dünya):** `metadata/dev.eytb.yml`
içindeki `AuthorName`, `WebSite`, `SourceCode`, `Repo`, `Binaries` ve `Builds.commit`
(etiketlendiği anda gerçek commit) — bunlar uydurulamaz. Dağıtım APK'sı x86_64'te,
`android.aapt2FromMavenOverride` olmadan derlenmeli (runbook §1.1/§2), yoksa F-Droid'in
yeniden derlemesiyle bayt-eşleşmez. İmza anahtarı bugün hâlâ değiştirilebilir (hiç
yayınlanmadı); ilk indirmeden sonra parmak izi kalıcıdır.


## Durum: ertelendi ama mekanizma hazır

Zincirin 11. aşaması, erteleme kararından **önce** başlamıştı ve imzalama altyapısını kurdu:

- `signing.gradle.kts` (repo kökü): anahtarı **ortamdan** okur (`EYTB_KEYSTORE`,
  `EYTB_KEYSTORE_PASSWORD` …); parola yoksa release'i **imzasız** bırakır ve tek satır loglar.
  Yani bugün `assembleRelease` çalışır, hiçbir şey imzalanmaz — istenen davranış bu.
- Anahtar depo **dışında**: `~/.eytb-keys/eytb-release.jks` (+ `passwords.env`, repo'da değil).
  Repoda hiçbir parola yok (ölçüldü).
- Runbook: `docs/release/signing.md` · sürüm notları: `docs/release-runbook.md`.

**Yapılması gereken tek şey (senin):** üretim için kendi anahtarını koy ve parolayı ortam
değişkenine ver. Ondan önce burada yapılacak iş yok.
