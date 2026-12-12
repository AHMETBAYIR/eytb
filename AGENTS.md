# eytb

Ebeveyn denetimli unofficial YouTube client. Bir ebeveyn **kanal allowlist** belirler; çocuk yalnızca o kanalları izleyebilir, **günlük bütçe** ve **program penceresi** sınırlarına uyar. Tek uygulama — cihazın tamamını denetleyen bir paket değil.

Kapsam ve kararlar: `.scratch/eytb-v1/spec.md`, `docs/adr/`, `GLOSSARY.md`.

## Modüller

| Modül | İçerik | Android'siz test |
|---|---|---|
`:policy` | **İçerik kapısı**'nın karar mantığı: allowlist, program penceresi, günlük bütçe, güvenilir saat | ✅ |
`:gate` | `ContentSource` arayüzü + `GatedContentSource` decorator (tek içerik yolu) | ✅ |
`:data-extractor` | Extractor'a dayanan `ContentSource`; DASH manifest üretimi; parça seçimi | ✅ (birim) |
`:data-index` | Yerel arama indeksi arayüzü + Türkçe katlama | ✅ |
`:auth` | PIN doğrulama, deneme merdiveni, yeniden kilitlenme | ✅ (`javax.crypto`) |
`:canary` | Günlük entegrasyon canary'si; CI'da kırmızı olursa release durur | JVM |
`:playback` | Media3 oynatma, oturum, bildirim (yapım aşamasında) | — |
`:app` | Compose UI + adaptörler (SharedPreferences, ProcessLifecycle, OkHttp) | — |

## Değişmezler

- **Kanalı allowlist'te olmayan video hiçbir yoldan oynanamaz** (ADR-0001). Karar liste render'ında değil, oynatma anında verilir. Yeni bir içerik yolu eklenirse aynı kapıdan geçmek zorunda; kapıyı atlayan yol bir bug'dır.
- **`:app` extractor tiplerini görmez.** Extractor `:data-extractor` içinde `implementation` ile tutulur; public API yalnızca `HttpFetcher` ve `ContentSource`.
- **`:policy`, `:gate`, `:auth`, `:data-index` Android tipi içermez** — bu yüzden kurallar emülatörsüz test edilir.
- **Lisans GPL-3.0-or-later** (extractor gereği). Kaynak yayınlanır.
- **Dağıtım: F-Droid artık zorunlu değil.** Ürün sahibi F-Droid'i kritik saymıyor; imzalı APK'lar doğrudan GitHub Releases'ten de çıkabilir. F-Droid'e girmek *istenirse* yapılır — kodu o kısıtlara göre eğmeyiz. Play Store ise kapalı: YouTube'dan içerik çeken hiçbir istemci orada yayınlanamıyor.
- **x86 yok**: `abiFilters` yalnızca `arm64-v8a`, `armeabi-v7a`.
- **`media3-cast` yasak — sebep F-Droid değil, LİSANS:** Google Cast SDK kapalı kaynaktır, GPL-3.0 lisanslı bir uygulamayla birleştirilemez. `media3-decoder-ffmpeg` ise artık **serbest** (LGPL/GPL, GPL-3 ile uyumlu) — gerekiyorsa kullanılır, ama APK boyutu ve derleme yükü yüzünden önce Media3 `Transformer` tercih edilir.
- **Uygulama sabitleme / kiosk / Device Owner YOK.** `startLockTask`, `setLockTaskPackages`, `LOCK_TASK` modu, ekran sabitleme, `DevicePolicyManager` kullanılmaz — ne üründe ne testte. Ebeveyn kilidi **uygulama içidir**: PIN + `ParentSession` + `RelockPolicy`. Cihaz seviyesinde kilit kullanıcıyı telefonundan kilitleyebilir ve zaten ADR-0001/0002'de reddedildi. `am start --lock-task` ile test etmek de yasak.
- **Tarayıcı taklidi (TLS parmak izi) yok**: HTTP katmanı düz `HttpURLConnection`. YouTube'un bloklaması TLS'ten değil, InnerTube istemci matrisi + PO token'dan geliyor (ADR-0002'deki tetikleyiciye bakınız).

## Komutlar

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
./gradlew :app:assembleDebug
./gradlew :policy:test :gate:test :auth:test :data-index:test :data-extractor:test
./gradlew :canary:run          # gerçek YouTube'a karşı entegrasyon kanıtı
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
```

`/tmp` yazılamaz — `$TMPDIR` kullan. AGP'nin Maven `aapt2`'si x86_64 olduğu için bu cihazda `~/.gradle/gradle.properties` içinde `android.aapt2FromMavenOverride` gerekir (commit edilmez, CI'de gerekmez).

## Agent skills

### Issue tracker

Issue'lar ve spec'ler bu repoda `.scratch/<feature-slug>/` altında markdown dosyaları olarak yaşar. Bakınız `docs/agents/issue-tracker.md`.

### Triage labels

Beş kanonik triage rolü; label string'leri rol adlarıyla aynı. Bakınız `docs/agents/triage-labels.md`.

### Domain docs

Single-context: repo kökünde `GLOSSARY.md` ve `docs/adr/`. Bakınız `docs/agents/domain.md`.
