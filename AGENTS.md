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

- **Kanallı allowlist'te olmayan video hiçbir yoldan oynanamaz** (ADR-0001). Karar liste render'ında değil, oynatma anında verilir. Yeni bir içerik yolu eklenirse aynı kapıdan geçmek zorunda; kapıyı atlayan yol bir bug'dır.
- **`:app` extractor tiplerini görmez.** Extractor `:data-extractor` içinde `implementation` ile tutulur; public API yalnızca `HttpFetcher` ve `ContentSource`.
- **`:policy`, `:gate`, `:auth`, `:data-index` Android tipi içermez** — bu yüzden kurallar emülatörsüz test edilir.
- **Lisans GPL-3.0-or-later** (extractor gereği). Kaynak yayınlanır; Play Store hedef değil.
- **x86 yok**: `abiFilters` yalnızca `arm64-v8a`, `armeabi-v7a`.
- Media3'ten `media3-cast` (kapalı kaynak Cast SDK) ve `media3-decoder-ffmpeg` (özgür değil) **asla** kullanılmaz.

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
