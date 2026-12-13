# eytb neyin üzerine kurulu

Bu dosya, projenin hangi koda ve hangi fikre dayandığını kaydeder. Lisans uyumu için
de gereklidir: eytb **GPL-3.0-or-later**'dır ve extractor GPL-3 olduğu için bu değiştirilemez.

## Çalışma zamanı bağımlılıkları

| Bileşen | Lisans | Ne için |
|---|---|---|
**NewPipeExtractor** `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (JitPack) | **GPL-3.0-or-later** | YouTube'dan veri çekmenin **tek** yolu. `:data-extractor` içinde `implementation` ile tutulur; `:app` bu tipleri görmez |
**Media3 / ExoPlayer** `1.11.1` (`exoplayer`, `exoplayer-dash`, `session`, `ui`, `transformer`, `datasource`) | Apache-2.0 | Oynatma, oturum, bildirim, DASH, muxing |
**Jetpack Compose + Material3** (BOM 2025.10.01) | Apache-2.0 | Arayüz |
**AndroidX Lifecycle / Room** | Apache-2.0 | Yaşam döngüsü, yerel indeks |
**Cronet** `org.chromium.net` (Chromium) | BSD-3-Clause | HTTP/2 + QUIC. **Modül hazır, henüz bağlanmadı** |
**jsoup** (extractor'ın çektiği) | MIT | HTML ayrıştırma |
**protobuf-javalite** | BSD-3-Clause | InnerTube protobuf |
**Rhino / rhino-engine** | MPL-2.0 | `n`-sig çözümlemesi |
**nanojson** | Apache-2.0 | JSON |
**Kotlin stdlib** | Apache-2.0 | Dil |
**JUnit 5** (yalnızca test) | EPL-2.0 | Testler |

**Yasak olanlar:** `media3-cast` (kapalı kaynak Google Cast SDK — GPL-3 ile birleştirilemez),
`media3-decoder-ffmpeg` (gerekmiyor; `Transformer` transmux yeterli).

## Fikir olarak alınanlar — **kod değil**

Bu projelerin *tasarımı* okundu; hiçbirinden kopyala-yapıştır yapılmadı. Ölçüm
(2026-12-12): `NewPipeContentSource.kt` (bizim, 248 satır) ile LibreTube'un
`NewPipeMediaServiceRepository.kt` (520 satır) arasında **ortak 3 uzun satır** var ve
üçü de `import` ifadesi.

| Kaynak | Alınan fikir | Nerede |
|---|---|---|
**LibreTube** (GPL-3.0) | Tek `MediaServiceRepository` arayüzü + üstünde decorator; extractor→model eşlemesinin şekli | `:gate` (`ContentSource` + `GatedContentSource`) |
**DetoxDroid** (GPL-3.0-only) | Bütçenin **program penceresi açılışına** çıpalanması; saat hilesine dayanıklı `TrustedClock`; PIN deneme merdiveni | `:policy`, `:auth` |
**ScreenTime** (Unlicense) | Minimal kullanım defteri şeması | `:policy/BudgetLedger` |
**yt-dlp** (Unlicense) | İndirme hattı semantiği: `.part` + yeniden adlandırma, devam ettirme, geçici 403'ü kalıcı hatadan ayırma, format seçimi | `:download` |
**NewPipe** (GPL-3.0) | Kanal sekmelerinden akış okuma, PO token'ın bu sürümde gereksizliği, canary fikri | `:data-extractor`, `:canary` |

## Sıfırdan yazılanlar

`:policy`, `:gate`, `:auth`, `:data-index`, `:index-room`, `:download`, `:playback`,
`:net`, `:app` ve `:canary` — hepsi bu proje için yazıldı. Kararların gerekçeleri
`docs/adr/` altında.

## Yeniden kullanım politikası — **kopyala, uyarla, atıf ver**

ADR-0005: UI kodu ve ek özellikler **kopyalanarak** alınır; sıfırdan yazılmaz.

- Kopyalanan her dosyanın başına kaynak + lisans başlığı konur.
- Kullanmadığımız özellikler **silinir** (kopyalamanın tek gerçek riski ölü kod).
- Veri modeli bizim DTO'muza eşlenir; iki model yan yana yaşamaz.
- **İçerik kapısını atlayan kod kopyalanmaz** (ADR-0001).
- Her kopyalama `docs/ATTRIBUTION.md`'deki tabloya yazılır.

### Kopyalanan dosyalar

| Kaynak | Hedef | Satır | Not |
|---|---|---|---|
_(agent raporu gelince doldurulacak — Flow UI kopyası devam ediyor)_

### Lisans sonucu

LibreTube ve Flow **GPL-3.0 (yalnız v3)** olduğu için eytb'nin lisansı **`GPL-3.0`**
olarak bildirilir; "or later" ifadesi ADR-0005 ile kaldırıldı.
