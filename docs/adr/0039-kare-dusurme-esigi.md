# 0039 — Kare düşürme eşiği: Media3'ün geç-kalma tahminli girdi düşürmesi kapalı

Tarih: 2026-12-17 · Durum: Kabul · İlgili: ADR-0037, ADR-0038

## Bağlam

Ürün sahibi "düşen kareler çok mu?" diye ölçüm istedi. Cihazda (OnePlus telefon, 0.12.20)
`mTgcoYilT60` / Bilgili Naci 11 videolarında İstatistikler sayfası okundu; ilk ölçümlerde
%1,9–3,9 düşen kare görüldü. Ancak bu ölçümler ayarlar/istatistik sayfasını açıp kapatan
ve `uiautomator dump` yapan oturumlardı; **temiz (zero-touch) oynatma** geçici 1 Hz sayaç
loguyla ayrıca ölçüldü.

Ölçüm (Bilgili Naci 11 `v:bf9e89cc`, HLS 720p `video-95`, AVC `avc1.64001F`, donanım
`c2.qti.avc.decoder`, ~25 fps; fast-start 480p→720p geçişi sonrası, cihaza hiç dokunmadan;
CPU boşta, sıcaklık 35,7 °C, tamponlanma yok):

| Yapı | Pencere | Çizilen | Düşen | Oran |
|---|---|---|---|---|
| Varsayılan (`15_000 us`) | 30 sn | +764 | +9 | **%1,16** |
| Varsayılan (`15_000 us`) | 35 sn | +916 | +12 | **%1,29** |
| `C.TIME_UNSET` | 44 sn | +1115 | +0 | **%0,0** |
| `C.TIME_UNSET` | 38 sn | +958 | +2 | **%0,21** |

`DASH VP9` akışında da benzer ~%2–2,5 düşünme görüldü; sorun kodek/konteyner değil
renderer zamanlamasıydı. Sayaçta `droppedInputBufferCount` 0 kaldı; düşenler çıktı
tarafında geç kalan kareler olarak sayılıyordu.

Media3 1.11 `MediaCodecVideoRenderer` içinde yeni bir varsayılan var:
`DEFAULT_LATE_THRESHOLD_TO_DROP_DECODER_INPUT_US = 15_000` (15 ms). `MediaCodecVideoRenderer.Builder`
ve `DefaultRenderersFactory.experimentalSetLateThresholdToDropDecoderInputUs` ile bu eşik
ayarlanabiliyor; `C.TIME_UNSET` "decoder girdisi düşürme kapalı" demek.

## Karar

`LegacySubtitleRenderersFactory` (zaten `DefaultRenderersFactory` alt sınıfı; `ExoPlayer.Builder`'a
tek fabrika) içinde `experimentalSetLateThresholdToDropDecoderInputUs(C.TIME_UNSET)` çağrılır.
Böylece Media3'ün 15 ms geç-kalma tahminiyle decoder girdisi düşürülmez; kare decoder'dan
geçer, gerçekten geç kalanı renderer kendi 30 ms eşiği (`MIN_EARLY_US_LATE_THRESHOLD`) ile
düşürmeye devam eder. Altyazı legacy yolu (ticket 34) aynen korunur.

## Sonuç

- Temiz 720p HLS oynatmada düşen kare **%1,2 → ~%0–0,2**.
- Ölçüm notu: İstatistikler/ayarlar sayfasını açıp kapamak ve `uiautomator` benzeri
  otomasyon kare düşürme sayacını **belirgin şişirir** (aynı videoda %1,9–3,9). Kullanıcıya
  "düşen kare" raporlanırken zero-touch ölçüm esas alınmalı.
- Test: `PlayerFrameDropPolicyTest` fabrika kodunda `C.TIME_UNSET` ve `ADR-0039`
  bağlantısını doğrular. Cihaz kanıtı 0.12.21 sürüm notundadır.
