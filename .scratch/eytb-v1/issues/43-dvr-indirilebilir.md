# 43: DVR kaydı indirilebilsin

**What to build:** Yayını bitmiş canlı yayının **DVR** kaydı indirilebilsin.

**Status:** ready-for-agent — karar: (a) iz demeti (ADR-0010)

## Bugün

- Canlı yayın: indirilemez (doğru — akış bitmez)
- **DVR (yayın bitti)**: `POST_LIVE_STREAM` → DVR DASH üreticisi çalışıyor, **ama indirilemiyor**:
  indirici aralıklı (`Range`) indirme yapıyor, DVR manifesti aynı hattan geçmiyor. Ticket 37'nin
  raporu bunu açıkça "not working" olarak yazdı.

## Neden gerekli

Çocuğun "yarın çevrimdışı izleyeceğim" dediği şey genelde **kaçırdığı canlı yayın**: ders, maç,
etkinlik. İndirilemezse o ihtiyaç hiç karşılanmıyor.

## Kurallar

- DVR = normal video (ADR sonrası net): seek var, indirme **var**, `CANLI` rozeti **yok**.
- İndirme yolu bugünkü hattı kullanır; DVR manifesti zaten **tek `Representation`** üretiyor,
  paralel indirme ve mux aynı şekilde çalışmalı.
- Canlı (bitmemiş) yayında indirme **hâlâ yok**.

## Kabul

- [ ] Bitmiş bir yayının VOD kimliğiyle indirme **çalışıyor** (dosya oynuyor, ses var)
- [ ] Bitmemiş canlıda indirme düğmesi **yok**
- [ ] Test: DVR manifestiyle `DownloadSpec` üretimi + "canlıda indirme yok" testi
- [ ] Cihaz kanıtı: bir DVR indirmesi tamamlanmış, satır `DONE`, dosya boyu > 0

## Ölçülen engel (uygulama sırasında)

1. **Byte aralığı yok**: DVR `SegmentTemplate` + `sq=$Number$` akışı; `initRange`/`indexRange`
   hiç yok. `DownloadSpec.from` `hasByteRanges` istiyordu → düzeltildi, `SegmentDownloader`
   yazıldı (sq döngüsü, devam edebilir sidecar).
2. **Asıl engel**: YouTube DVR'i **VP9/Opus (webm)** veriyor. Cihazda 5 bitmiş yayın tarandı:
   5 `vp9`, **0 `avc1`**. Mux kuralı MP4 istiyor (`DownloadSpec.MP4_VIDEO`) → webm çifti
   reddediliyor. Reddetmek **doğru**: webm'i MP4'e muxlamak bozuk dosya üretir.

Düğme bu yüzden dürüst: muxlanabilir çift yoksa indirme **sunulmuyor**.

## Karar gerekiyor: indirme modeli

| | Yaklaşım | Bedel |
|---|---|---|
**(a)** | **İki dosya** (video.webm + audio.webm) + tanımlayıcı; oynatmada `MergingMediaSource` | İndirme "tek dosya" varsayımı değişir: alan hesabı ve silme N dosya toplar |
**(b)** | Tek `.webm` (Matroska) mux | Android `MediaMuxer` webm yazmıyor; Media3'te Matroska muxer yok → yerel kütüphane |
**(c)** | VP9/Opus → H.264/AAC dönüştür, MP4 mux | Kayıplı yeniden kodlama, cihazda pahalı, kalite düşer |
**(d)** | DVR indirilemesin (bugünkü durum) | Ticket'ın amacı karşılanmıyor |

Öneri: **(a)** — yeniden kodlama yok, yeni yerel bağımlılık yok, ExoPlayer webm'i zaten oynatıyor
(cihazda `vp9` var). Ve geleceğe de doğru: her format çifti çalışır.

## Karar (ürün sahibi): (a) + webm

**ADR-0010 uygulanacak: mux tamamen kalkıyor.** İndirme = iz demeti (video + ses ayrı dosya),
oynatma `MergingMediaSource` ile birleştirir. webm çifti böylece indirilebilir; yeniden kodlama yok,
yeni yerel kütüphane yok.
