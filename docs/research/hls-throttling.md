# HLS parça hızı ölçümü — identity / gzip / paralel ön-getirme (2026-12-16)

Amaç: 720p HLS'te görülen 1.5–13 s takılmaların HLS parça indirmesindeki bir throttling'den
mi, `Accept-Encoding`/paralel ön-getirme eksikliğinden mi geldiğini ölçmek (yt-dlp incelemesi §9-D).
Ölçüm bu makineden, ağ üzerinden, **telefona dokunmadan** yapıldı; betik repoda değil
(`/data/data/com.termux/files/usr/tmp/hls-measure/measure_hls.py`).

## Yöntem

- Video: `dQw4w9WgXcQ` (gated değil; embed yanıtında `hlsManifestUrl` var).
- Akış: eytb `web_embedded` tarifi (embed sayfası + `SOCS=CAI`, player JS, player POST) →
  master `/n/` yalnız **bir kez** POC `solve_n.js` ile çözüldü; master 200.
- Varyant: ilk 720p `avc1` satırı (`avc1.4D401F`, `BANDWIDTH≈1.25 Mb/s`, `FRAME-RATE=25`),
  varyant playlist 200, **8 parça** (ilk 8 satır). Varyant/parça `/n/` değerlerine **dokunulmadı**
  (çift çözüm 403 üretir; §8.4).
- Her parça tam GET (Range yok); sıra: 8 parça sequential `Accept-Encoding: identity`,
  8 parça sequential `Accept-Encoding: gzip`, ilk 3 parça 3 iş parçacıklı paralel `identity`.
  İki tur (soğuk/ılık) aynı taze URL'lerle; toplam 38 parça GET'i (+ embed/player/master/variant).
- Parça host'u: tek host `rr3---sn-u0g3uxax3-pnuel.googlevideo.com` (8 parçanın hepsi).
  Bayt boyutları 520 760–1 074 232 B (toplam 6 476 224 B / 8 parça ≈ 6.18 MiB).

## Sonuçlar

### Sequential (8 parça toplamı)

| Mod | Tur | HTTP | Toplam bayt | Toplam süre | Toplam kbit/s (parça ort. toplamı) |
|---|---|---:|---:|---:|---:|
| `identity` | 1 (soğuk) | 200×8 | 6 476 224 | 5.21 s | 81 717 |
| `gzip` | 1 | 200×8 | 6 476 224 | 5.56 s | 74 476 |
| `identity` | 2 (ılık) | 200×8 | 6 476 224 | 5.57 s | 74 432 |
| `gzip` | 2 | 200×8 | 6 476 224 | 5.57 s | 74 373 |

`gzip` isteklerine yanıt **hiçbir zaman** `Content-Encoding` taşımadı; süre/bayt identity ile
aynı. Yani parça gövdesi sıkıştırılmıyor, başlığın hız etkisi yok (yine de deterministik olsun
diye playback DataSource'una `identity` açıkça eklendi).

### Parça başına hız (identity)

| Parça | Bayt | Tur 1 süre / hız | Tur 2 süre / hız |
|---:|---:|---:|---:|
| 0 | 827 576 | 595 ms · 11 133 kbit/s (TTFB 127 ms) | 713 ms · 9 284 kbit/s (TTFB 36 ms) |
| 1 | 791 480 | 430 ms · 14 737 kbit/s | 677 ms · 9 348 kbit/s |
| 2 | 1 041 144 | 894 ms · 9 314 kbit/s | 892 ms · 9 334 kbit/s |
| 3 | 520 760 | 449 ms · 9 270 kbit/s | 450 ms · 9 262 kbit/s |
| 4 | 589 944 | 503 ms · 9 381 kbit/s | 508 ms · 9 283 kbit/s |
| 5 | 1 074 232 | 936 ms · 9 180 kbit/s | 924 ms · 9 298 kbit/s |
| 6 | 707 256 | 595 ms · 9 510 kbit/s | 604 ms · 9 368 kbit/s |
| 7 | 923 832 | 804 ms · 9 191 kbit/s | 798 ms · 9 256 kbit/s |

Tur 1'in ilk iki parçası ısınma/önbellek lehine hızlı; sonrasında hız parça başına ~9.2–9.5
Mbit/s'te **sabit**. Parça içinde bayt eşiğinden sonra hız düşmesi görülmedi (0.5–1.07 MiB
aralığında; 64 KiB parça okuma zamanları doğrusal). 1.5–13 s'lik takılmaların kaynağı bu
parça indirmesi değil (muhtemelen cihaz tarafı ağ/çözümleme veya başka host/oturum koşulları).

### Paralel ön-getirme (ilk 3 parça, identity)

| Tur | Duvar süresi | Toplam bayt | Toplam hız | Parça hızları |
|---:|---:|---:|---:|---|
| 1 | 2.28 s | 2 660 200 | 9 347 kbit/s | 3 212 · 2 787 · 4 041 kbit/s |
| 2 | 2.30 s | 2 660 200 | 9 254 kbit/s | 4 606 · 2 829 · 3 625 kbit/s |

Sequential ilk 3 parça (identity): Tur 1 `0.595+0.430+0.894 = 1.92 s`; Tur 2
`0.713+0.677+0.892 = 2.28 s`. Paralel ön-getirme **hız kazandırmıyor**: toplam bant genişliği
~9.3 Mbit/s'te paylaşılıyor (3 parça toplamı sequential ortalamayla aynı), duvar süresi Tur 2
ile baş başa; paralel 3 parça aynı anda indiğinde her biri ~3–4 Mbit/s'e düşüyor. Bu, buffer'ı
daha hızlı doldurmuyor; yalnız ilk parça TTFB'sini değil, toplam süreyi bant genişliği
paylaşımına çeviriyor.

## Sınırlar

- Tek video, tek varyant (720p 25fps), tek host, tek oturum; iki tekrar (aynı URL'ler, sıcak
  CDN). 4K/VP9/AV1, DASH (`videoplayback` + `sq`), canlı HLS, yavaş mobil ağ ve cihaz üzeri
  (ExoPlayer/OkHttp) ölçülmedi.
- `FRAME-RATE=25` bu videonun master'ında böyle; 30/60 fps varyantları ve farklı hostlar
  ayrıca ölçülmedi.
- Parça başına 0.5–1.07 MiB'de eşik sonrası yavaşlama aranmadı; daha büyük dosyalar/DASH
  parçaları için ayrı ölçüm gerekir.

## Karar

- **Prefetch uygulanmadı**: ölçüm net kazanç göstermiyor (toplam hız aynı, duvar süresi Tur 2
  ile aynı); mevcut akışa kuyruk/önbellek karmaşıklığı eklemek gereksiz risk olurdu. Öneri:
  takılma şüphesi sürerse cihazda `ExoPlayer`/host bazlı ölçüm (TTFB + buffer) tekrarlanmalı.
- **`Accept-Encoding: identity` eklendi**: `PlaybackHttpDefaults.DEFAULT_REQUEST_PROPERTIES`
  → `PlaybackService` `DefaultHttpDataSource.Factory.setDefaultRequestProperties` (test:
  `PlaybackHttpDefaultsTest`). Ölçümde fark yok ama sıkıştırılmış gövde riskini kayda geçirir.
