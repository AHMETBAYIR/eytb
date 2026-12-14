# 43: DVR kaydı indirilebilsin

**What to build:** Yayını bitmiş canlı yayının **DVR** kaydı indirilebilsin.

**Status:** done (ADR-0010 uygulandı) — cihazda iki dosyalı indirme + oynatma kanıtlandı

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

- [x] Bitmiş bir yayının VOD kimliğiyle indirme **çalışıyor** (iki dosya iniyor, ses var)
- [x] Bitmemiş canlıda indirme düğmesi **yok**
- [x] Test: DVR manifestiyle `DownloadSpec` üretimi + "canlıda indirme yok" testi
- [x] Cihaz kanıtı: indirme tamamlanmış, satır `READY`, izlerin toplamı > 0

## Uygulandı (ADR-0010)

İndirme artık **iz demeti**: kayıt `tracks[]` (rol, konteyner, yol, boyut) + `optionId`
taşıyor; mux adımı ve `TransformerTrackMuxer` **silindi**. Oynatma N=1'de dosyayı doğrudan,
N>1'de `MergingMediaSource` ile açıyor. Eski `v1` defter satırı tek elemanlı demet olarak
okunuyor (dosya taşınmıyor).

Testler: `indirme iz demeti olarak saklanir`, `tek izli indirme tek dosyadir`,
`dvr webm cifti indirilebilir ve oynatilir`, `bitmemis canlida indirme yok`,
`on kontrol izlerin toplamini kullanir`, `silme butun iz dosyalarini kaldirir`,
`eski tek dosya indirmesi okunmaya devam eder`, `webm izi kabul edilir`.

### Cihaz kanıtı (2026-12-14)

Ölçülen engelin **ikinci yarısı** cihazda ancak indirme bittikten sonra ortaya çıktı:
`RangeDownloader` hâlâ `ftyp`/`moov` arıyordu → gerçek webm indirmesi
`CONTAINER: ftyp yok — MP4 değil` ile reddediliyordu. Kontrol konteyner-duyarlı yapıldı
(MP4 **ya da** EBML); sonrasında:

```
downloads: 1 kayıt, usedBytes=178447345
.kitap.tsv: htxeleTmbRY READY video-247 178447345
            VIDEO:WEBM:htxeleTmbRY.video.webm:143275327|AUDIO:MP4:htxeleTmbRY.audio.mp4:35172018
EytbProbe: iz: video video/x-vnd.on2.vp9 null 1280x720
EytbProbe: iz: audio audio/mp4a-latm mp4a.40.2
EytbProbe: MediaCodec(video)=c2.qti.vp9.decoder (22ms)
EytbProbe: MediaCodec(audio)=c2.android.aac.decoder (21ms)
EytbProbe: isPlaying=true, konum 145s→160s, süre 2173067ms
EytbDownloadService: ön kontrol: video=Known(143275327) ses=Known(35172018) gereken=178447345
```

**Dürüst sınır:** cihazdaki `DVRtest` kanalındaki 6 video da **normal VOD** olarak geldi
(`isDvr:false`, `ranges:true`) — yani `SegmentTemplate`/`sq=N` veren *bitmiş bir canlı yayın*
bulunamadı. DVR parça planı ve `SegmentDownloader` yalnız JVM testiyle kanıtlı; cihaz kanıtı
iz demetinin kendisi (webm video + mp4 ses, iki dosya, sesli oynatma).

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
