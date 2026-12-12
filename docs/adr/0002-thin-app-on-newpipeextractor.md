# İnce uygulama: NewPipeExtractor + kendi Compose UI (fork değil)

eytb, mevcut bir istemciyi fork etmek yerine **NewPipeExtractor'ı sürümlenmiş bir bağımlılık** olarak kullanan ince bir uygulama olacak; UI **Compose + Material3 + Media3** ile kendi yazılıyor. Belirleyici kısıt projenin **sürekli güncelleme almak zorunda** olması: extraction kırılması (PO token, SABR, 403 dalgaları) bu tür istemcilerin bir numaralı bozulma sebebi, dolayısıyla düzeltmelerin upstream'den (NewPipeExtractor) gelmesi, bir fork'un UI churn'ünü sürekli merge etmekten çok daha sürdürülebilir.

LibreTube'dan yalnızca **575 satır** eşleme kodu alınıyor — `MediaServiceRepository.kt` (55) + `NewPipeMediaServiceRepository.kt` (520) — **7.561 satır XML layout ve 56 Fragment alınmıyor**.

## Considered Options

- **LibreTube fork** (karşılaştırma raporunun ilk önerisi). İlk çalışan sürüme en hızlı yol, ama ~38 bin satır Kotlin ve 52 günde 208 dosyalık churn devralınır. Ayrıca extractor'ı kendi fork'undan geliyor ve o fork **90 günde 1 commit** (2026-09-22'de donmuş), upstream ise 90 günde 109 commit. Ayrıca UI'ı Views/XML'dir (Compose değil) — raporun bu iddiası yanlıştı, `docs/research/yt-clients-comparison-5.md` içinde düzeltildi.
- **PipePipe fork.** Filtrelemeyi UI'ın *altında* yapıyor (istenen şekil), ama 3 repo + submodule senkronu gerektiriyor ve `master` gitlink'i kırık.
- **WizeStream fork.** eytb'nin ~%60'ı zaten yazılmış, ama engellemesi fail-open — ADR-0001 ile doğrudan çelişir.

## Consequences

- Ekran maliyeti bize ait; hedef **5 ekran** (kanal seçici, feed, player, PIN kapısı, ayarlar).
- Güncelleme temposu bir CI yükümlülüğü getiriyor: günlük extraction canary + extractor sürüm bump'ı. "Sürekli güncelleme" bir niyet değil, mekanizma.
- eytb **GPL-3.0-or-later** olmak zorunda (extractor GPL-3); kaynak yayınlanacak ve Play Store zaten kapalı → dağıtım F-Droid/APK.
- **Kontenjans: tarayıcı taklidi (TLS parmak izi) yok.** HTTP katmanı bilinçli olarak düz `HttpURLConnection`; `curl_cffi` muadili bir tarayıcı taklitçisi kullanılmıyor. Gerekçe kanıtlı: YouTube'un bloklaması TLS parmak izinden değil, InnerTube istemci matrisi + PO token rejiminden geliyor — `curl_cffi` desteği olan `yt-dlp` bile bunu YouTube extractor'larında **hiç** kullanmıyor (`yt_dlp/extractor/youtube*.py` içinde sıfır `impersonate` referansı); orada Cloudflare korumalı siteler için var.
- **Tetikleyici.** Canary **3 gün üst üste** 403/429 yüzünden kırmızıysa ve upstream'de düzeltme yoksa, tarayıcı taklidi yeniden değerlendirilir. O gün seçenekler: `curl-impersonate`'i NDK ile BoringSSL+curl derlemek ("native kod yok" duruşu biter) veya Cronet (Chromium ağ yığını, ama **önceden derlenmiş `.so` gönderdiği için F-Droid reddeder**). Bugün ikisi de alınmıyor.
