# eytb

**Ebeveyn denetimli, kanal allowlist'li YouTube istemcisi** — çocuk yalnızca ebeveynin izin verdiği
kanalları izler; günlük süre ve program penceresiyle sınırlanır. Reklamsız, hesapsız; izleme
verileri cihazda kalır. Varsayılan açık, kapatılabilir **anonim kullanım sayacı** yalnız rastgele
kurulum kimliği, sürüm ve Android API seviyesini günde en fazla bir kez gönderir (ADR-0041).

[![Lisans](https://img.shields.io/badge/lisans-GPL--3.0-blue.svg)](LICENSE)
[![Sürüm](https://img.shields.io/github/v/release/AHMETBAYIR/eytb)](https://github.com/AHMETBAYIR/eytb/releases)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3ddc84.svg)](https://developer.android.com)

> Tek uygulama. Cihazı kilitlemez, ekran sabitleme/kiosk kullanmaz; kural **uygulamanın içinde**
> uygulanır.

---

## Ne yapar

- **İçerik kapısı (tek yol):** kanalı izin listesinde olmayan bir video **hiçbir yoldan**
  oynanamaz — arama, kanal sayfası, oynatma listesi, kuyruk, indirme, öneri dahil. Karar liste
  render'ında değil, **oynatma anında** verilir ([ADR-0001](docs/adr/0001-fail-closed-channel-allowlist.md)).
- **Profil başına sınırlar:** her çocuk ayrı profil — kendi kanal listesi, günlük süresi, izleme
  saati, kanal başına dakika tavanı, geçmişi, listeleri ve indirmeleri.
- **Günlük bütçe + program penceresi:** süre dolunca ya da pencere dışında uygulama kilitlenir.
  Saat dilimi cihaz düzeyinde sabittir (PIN ile); güvenilir saat sunucu `Date` başlığıyla
  doğrulanır, yeni gün ancak doğrulanmış zamanla açılır ([ADR-0012](docs/adr/0012-guvenilir-saatin-dogrulanmasi-ve-saat-dilimi.md)).
- **Ebeveyn PIN'i:** PBKDF2 + deneme merdiveni + yeniden kilitlenme; PIN değiştirme,
  **tüm veriyi sıfırlama** ve **geçmiş silme** yalnız ebeveyne aittir (çocuk geçmişi görür, silemez).
- **Çevrimdışı arama:** kendi yerel indeksin üzerinde — Türkçe katlamalı, kanal adıyla da bulur.
- **Oynatıcı:** hız, altyazı, kalite menüsü, sessiz kısmı atlama, canlı yayın (DVR dahil).
- **Arka planda oynatma düğmesi:** basılınca görüntü kapanır, yalnız ses çalar; süre bütçeye
  sayılır, bütçe/pencere ya da video bitince durur ([ADR-0013](docs/adr/0013-arka-planda-oynatma-dugmesi-yalniz-ses.md)).
- **İndirme:** çözünürlük/kodek/ses-only seçenekleri, iz demeti (mux yok), kesinti kurtarma, kuyruk.
- **Tanılama raporu:** ebeveyn "Dışa aktar" der, tek dosya paylaşılır; **izleme geçmişi, başlık,
  arama asla içinde yoktur** — hiçbir şey otomatik gönderilmez.
- **Anonim kullanım sayacı (varsayılan açık):** Ebeveyn → Gizlilik anahtarı kapatılabilir.
  Açıkken cihazda rastgele üretilen kurulum kimliği, uygulama sürümü ve Android API seviyesi
  günde en fazla bir kez küçük sunucuya gider. Video, kanal, geçmiş, profil, PIN, cihaz kimliği
  veya reklam kimliği gönderilmez; sunucu kodu IP okumaz/saklamaz ([ADR-0041](docs/adr/0041-anonim-kullanim-sayaci.md)).
- **Uygulama içi güncelleme:** ebeveyn ekranındaki "Güncellemeleri denetle" sabit GitHub Releases
  API'sine bakar; uygulama ayrıca **günde bir kez** (yalnız açıkken; zamanlanmış iş yok) kendiliğinden
  denetler ve yeni sürümü popup ile bildirir. İndirme yalnız dokunuşla başlar; APK'nın SHA-256'sı
  `SHA256SUMS` ile, imza sertifikası yüklü uygulamayla doğrulanır; kurulum sistem ekranında onaylanır
  ([ADR-0034](docs/adr/0034-uygulama-ici-guncelleyici.md)).
- **Reklamsız — yapısal olarak:** YouTube'un oynatıcısı kullanılmaz; ham ses/video akışlarından
  DASH manifestini uygulamanın kendisi üretir ve doğrular.

## Ne yapmaz

Shorts · otomatik oynatma · hesap/giriş/senkron · yorum/beğeni/paylaş · Cast (kapalı kaynak lisans) ·
SponsorBlock/DeArrow · cihaz seviyesinde kilit/kiosk · düğmesiz arka plan sesi · x86 ·
üçüncü taraf analytics/reklam/çökme SDK'sı · izleme geçmişi/kanal/profil telemetrisi

## Kurulum

- [Sürümler](https://github.com/AHMETBAYIR/eytb/releases) sayfasından en yeni **imzalı APK**'yı
  (`eytb-<sürüm>.apk`) indir, yanındaki `SHA256SUMS` ile doğrula.
- Android "bilinmeyen kaynaklar" iznini ver. Eski/başka imzalı bir kurulumun üzerine kurulamaz.
- Ayrıntılı rehber: **[docs/kurulum.md](docs/kurulum.md)** (kanal ekleme, bütçe, pencere, profiller,
  güncelleme, hata bildirimi).

## Geliştirme

Gerekenler: **JDK 21**, Android SDK (compileSdk 37.2, Build Tools 36.0.0) · `minSdk 26` · Kotlin 2.5.0 · AGP 9.5.3 · Gradle 9.9.4.

```bash
export ANDROID_HOME=/path/to/android-sdk

./gradlew :app:assembleDebug          # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # imzasız (parola yoksa) ya da imzalı (aşağıya bak)
./gradlew :canary:run                 # gerçek YouTube'a karşı entegrasyon kanıtı

# testler (Android'siz koşanlar; :app:testDebugUnitTest içinde Robolectric/Compose UI testleri de var)
./gradlew :policy:test :gate:test :auth:test :data-index:test :data-extractor:test :crash:test \
          :index-room:testDebugUnitTest :download:testDebugUnitTest :lists:test \
          :playback:test :app:testDebugUnitTest
```

> **Termux notu:** Robolectric'in `librobolectric-nativeruntime.so` kütüphanesi glibc ister;
> Termux/Bionic JDK'sı bunu yükleyemez. Makinede Arch/glibc JDK 21 (`~/Apps/glibc/arch/...`)
> varsa `app/build.gradle.kts` birim test JVM'ini otomatik olarak `tools/glibc-java.sh` ile
> çalıştırır; CI ve normal Linux/macOS'ta ek bir şey gerekmez.

**İmzalı derleme** için `~/.eytb-keys/passwords.env` kaydedilir (`EYTB_KEYSTORE_PASSWORD` vb.) ve
`./gradlew :app:assembleRelease` koşulur; ayrıntı: [docs/release/signing.md](docs/release/signing.md).

### Modüller

| Modül | İçerik |
|---|---|
| `:policy` | Kapının karar mantığı: allowlist, program penceresi, günlük bütçe, güvenilir saat, profiller |
| `:gate` | `ContentSource` arayüzü + `GatedContentSource` — **tek içerik yolu** |
| `:data-extractor` | Extractor'a dayanan kaynak; DASH manifest üretimi + denetimi; parça seçimi |
| `:data-index` | Arama indeksi arayüzü + Türkçe katlama |
| `:index-room` | Room tabanlı yerel indeks + doldurma (derinlik 2000) |
| `:download` | İz demeti indirme, kuyruk, kesinti kurtarma |
| `:lists` | Yerel oynatma listeleri (izin birimi değil, düzen) |
| `:playback` | Media3 oynatma, oturum, bildirim, arka planda ses modu |
| `:auth` | PIN doğrulama, deneme merdiveni, yeniden kilitlenme |
| `:crash` | Yerel çökme raporu modeli + redaksiyon (saf JVM) |
| `:canary` | Günlük entegrasyon canary'si (gerçek YouTube) |
| `:app` | Compose UI + Android adaptörleri |

`:policy`, `:gate`, `:auth`, `:data-index` **Android tipi içermez** — kurallar emülatörsüz test edilir.
`:app` extractor tiplerini görmez; public API yalnızca `HttpFetcher` ve `ContentSource`'tur.

## Dokümantasyon

- **[docs/kurulum.md](docs/kurulum.md)** — kullanıcı için tek sayfalık kurulum rehberi
- **[docs/v1-kapanis.md](docs/v1-kapanis.md)** — ne var, ne kanıtlandı, ne yok (ölçülmüş sayılarla)
- **[GLOSSARY.md](GLOSSARY.md)** — terimler sözlüğü
- **[docs/adr/](docs/adr/)** — mimari karar kayıtları (allowlist, profil, PIN, arka planda oynatma, saat, anonim sayaç…)
- **[docs/ATTRIBUTION.md](docs/ATTRIBUTION.md)** — neyin nereden geldiği, dosya dosya lisans kaydı
- **`AGENTS.md`** — depoda çalışan ajanlar için kurallar, değişmezler, komutlar

## Lisans ve atıflar

**GPL-3.0-only** — tam metin [LICENSE](LICENSE), özet [NOTICE](NOTICE).
Extractor'ın GPL-3 lisansı nedeniyle lisans değiştirilemez; sonraki sürümlere otomatik geçiş klozu
yoktur. Kaynak, her sürümün yanında yayınlanır.

Başlıca dayanaklar: **NewPipeExtractor** (veri çekmenin tek yolu, GPL-3) · **Media3/ExoPlayer**
(oynatma) · **Jetpack Compose + Material3** (arayüz) · UI üslubu ve bileşenleri için **Flow**
(GPL-3) · fikir düzeyinde **LibreTube, NewPipe, yt-dlp, DetoxDroid, ScreenTime**.
Uygulama simgesi eytb'ye özeldir (kaynak: `docs/branding/eytb.png`). Ayrıntı: `docs/ATTRIBUTION.md`.

> eytb, YouTube veya Google ile ilişkili, onlar tarafından desteklenen ya da onaylanan bir ürün
> değildir. "YouTube" Google LLC'nin ticari markasıdır ve burada yalnızca yazılımın hangi içerikle
> uyumlu çalıştığını anlatmak için kullanılır.
