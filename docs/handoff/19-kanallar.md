# Handoff — ticket 22 + 19 (Kanallar sekmesi)

Bu dosya **taze bir oturum** içindir. Bağlam taşımadan, yalnız buradan ve işaret ettiği
dosyalardan başlanır.

## Tek cümle

eytb (ebeveyn denetimli unofficial YouTube istemcisi, Kotlin/Compose, GPL-3.0) yeni bir
Flow üslubuna geçti; sırada **beş sekmeli navigasyonun kurulması** ve **Kanallar sekmesi** var.
Sekiz mevcut ticket'ın altısı bitti, on kişi cihazda doğrulandı, 270 JVM testi yeşil.

## Önce oku (bu sırayla, hepsi kısa)

1. `AGENTS.md` — değişmezler, komutlar, cihaz kuralları, kopyalama politikası
2. `.scratch/eytb-v1/spec.md` §Kitle, §Navigasyon, §Kod kopyalama
3. `.scratch/eytb-v1/issues/22-video-meta-tarih.md` — **ilk yapılacak**
4. `.scratch/eytb-v1/issues/19-kanallar-sekmesi.md` — sonra bu (uygulama notları var)
5. `docs/adr/0001-fail-closed-channel-allowlist.md` — neden tek içerik yolu
6. `docs/adr/0005-copy-instead-of-rewrite.md` — neden kod kopyalıyoruz ve filtre kuralı
7. `docs/design/v1-screens.md` §"Seçilen üslup: D — Flow" — token'lar

## Neden 22 önce

`19` kanal satırında "son video 2 gün önce" gösterecek, ama `VideoSummary`'de **tarih alanı
yok**. 22 o alanı ekler (ekleme, `null` varsayılanlı) ve `:index-room` migration'ı. 22 bitmeden
19 yanlış inşa edilir.

## Durum — ne yapıldı, ne kanıtlandı

| Konu | Durum |
|---|---|
`01`–`10` | **done**. Fail-closed kapı, bütçe (kayıtlı, force-stop'a dayanıklı, kanal bazında), PIN (PBKDF2 600k), allowlist, FTS4 arama, indirme hattı, oynatıcı — hepsi cihazda kanıtlı |
`11` | kısmen: F-Droid metadata + verification + runbook var; **imzalı APK yok** |
`13,14,16,17,18` | kısmen — her birinde "Kısmen yapıldı" notu var, **okumadan başlama** |
UI | Flow üslubu uygulandı: 19 dosya / 1.746 satır kopyalandı (`docs/ATTRIBUTION.md`) |
Testler | 270 JVM testi yeşil |

## Tuzaklar (hepsi bu projede ısırdı)

- **`adb` için her zaman `-s localhost:5555`.** İkinci bir bayat transport görünüyor.
- **Debug köprüsünde `-n` zorunlu**: `am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump`.
  Örtük broadcast bu cihazda teslim edilmiyor (ölçüldü).
- **`PlayerView` Compose'da**: `factory` bir kez (`remember`), `update` yalnız `player` bağlar,
  `onDispose` oynatmayı **durdurur** (ürün kararı: arka planda ses yok). İhlali = siyah ekran.
- **`AppContainer.revision` ve `ParentSession.unlocked`**: `private set`. Yazmak için
  `flushBudget()` / `session.lock()` kullan.
- **`BuildConfig` üretilmiyor** (AGP varsayılanı). `BuildConfig.DEBUG` yazma.
- **XML yorumunda `--` yasak** — komutları manifeste değil `.kt` KDoc'una yaz.
- **`:policy`, `:gate`, `:auth`, `:data-index` Android tipi içermez.** Bozarsan 270 testin
  çoğu derlenmez.
- **`/tmp` yazılamaz**, `$TMPDIR` kullan. `export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk`.

## Cihaz nezaketi (ürün sahibi şikâyet etti)

Telefon kullanımda. **`am start` döngüsü yasak**; en fazla 2 açılış, en fazla 4 ekran görüntüsü.
Sayısal doğrulama tap'le değil `dump` ile. İş bitince `adb -s localhost:5555 shell am force-stop dev.eytb`.

## Bitiş tanımı

1. `./gradlew :app:assembleDebug` yeşil + `:policy:test :gate:test :index-room:testDebugUnitTest` yeşil
2. Kanallar sekmesi ve bir kanalın video listesi ekran görüntüsü (kendi gözünle bak)
3. `dump` çıktısındaki allowlist ile ekrandaki kanal sayısı aynı
4. Kanal allowlist'ten çıkarılınca satır anında kayboluyor
5. `git commit` **yok** — değişiklikleri bırak, ürün sahibi gözden geçirip commit'ler

## Bilinen açık uçlar (bu işin dışında, not olarak)

- PIN doğrulanamadı: son oturumda `123456` reddedildi (`failedPinAttempts:1`). Ebeveyn ekranı
  hiç ekran görüntülenmedi. Sekmeye geçerken bu netleşmeli.
- Hız hapı alt bardan kopuk duruyor (oynatıcı, kozmetik).
- Cronet modülü bağlı değil: ölçülmeden APK'ya katılmayacak.
