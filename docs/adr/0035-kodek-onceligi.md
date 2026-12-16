# Kodek önceliği: AV1 → VP9 → AVC1/H.264 çözünürlükten önce

## Bağlam

Aynı videonun akışları birden fazla kodekte gelir. Daha verimli bir kodek aynı bit hızında
daha iyi görüntü verir; aynı görüntü için daha az veri yeter. Eski seçim kuralı ("sınır içinde
en yüksek çözünürlük kazanır") bu yüzden daha verimli kodeki elerdi: 480p AV1 yerine 720p VP9
oynatırdı. 0.12.0'a kadar bu bilinçli bir tercihti ("görüntü kalitesi kodek verimliliğinden
önce"); karar aşağıdakiyle tersine çevrildi.

Ürün sahibi kararı (2026-12-16): "her video akışında varsa öncelikli olarak
AV1 → VP9 → AVC1/H.264" — **kodek ailesi çözünürlükten önce gelir**.

## Karar

Bizim kodun yaptığı her iz seçiminde (`:data-extractor/TrackSelector.pickVideoIndex` →
`ranked`) adaylar şu sırayla derecelenir:

1. **Kodek ailesi** (`codecRank`): AV1 → VP9 → AVC1/H.264. Yalnız cihazın çözebildiği
   aileler adaydır (`supportedCodecs`, kaynak `CodecCapability`; bilinmeyen kodek eşleşmez).
   Cihaz hiçbir bilinen kodeki desteklemiyorsa H.264'e düşülür (evrensel taban); o da yoksa
   tüm adaylar.
2. Sınır içinde **en yüksek çözünürlük** (ürün tavanı / veri tasarrufu tavanı).
3. Bit hızı (yüksek olan).

Uygulandığı yerler: normal DASH iz listesi; yedek yolun **varsayılan havuzu** (HLS varyantları
+ `tv_samsung` doğrudan formatları + SABR formatları tek aday havuzu; ADR-0033 ek); doğrudan
ve SABR seçimleri. Kullanıcının **açık seçimi** bu kurala tabi değildir (ne seçtiyse o oynar).

**Kural mutlaktır.** Çözünürlük, kodek önceliğini geçersiz kılmaz. Bilinen ve **kabul edilmiş**
sonuç (`TrackSelectorTest`: "vp9 144p avc1 720p'ye tercih edilir"): VP9 yalnız 144p'te varsa
(sınır 720, VP9'nun 1080p'si sınır üstünde) 720p avc1 yerine **144p VP9** oynar. Ürün sahibi
16 Aralık denetiminde bu sonucu gördü ve kuralı böyle bıraktı. Bir gün değişmek istenirse tek
yer `TrackSelector` sıralamasıdır (ör. çözünürlük farkı tek basamağı aşınca kodek önceliğini
düşüren bir eşik) — bugün yok.

**Yan etki (kayıtlı):** varsayılan havuzu SABR kazanırsa WebPO token'ı o anda üretilir
(ilk açılışta 0,5–1,5 sn; ölçüm). Eşit kodek/yükseklikte HLS'e geçilmedi — ürün sahibi bunu da
onayladı (ADR-0033 ek).

## Sınırlar ve sonuçlar

- **"Otomatik" (ABR) satırı ile canlı HLS'de uygulanmaz.** Orada varyantı Media3
  (`DefaultTrackSelector` / `HlsChunkSource`) bant genişliğine göre seçer; kodek ailesine
  bakmaz. Bilinen sınır: kapatılmak istenirse master playlist, tercih edilen kodek ailesinin
  varyantlarına süzülmelidir.
- Hangi videoda hangi aileler olduğu videoya göredir (HLS `visionos` avc1 + vp09; SABR
  `web_embedded` VP9/AV1). Kural yalnız mevcut adaylar arasında işler.
- Etiketler: aynı yükseklikte iki satır varsa kodek ailesi etikete girer ("720p VP9"); menü
  sırası yükseklik azalandır (`PlayerSettingsState`).
- Bakım: sıra tek yerde (`TrackSelector`); testler `TrackSelectorTest` (kodek çözünürlükten
  önce; AV1 > VP9; H.264 yalnız kalan seçenekse) ve `EmbeddedStreamsTest` (varsayılan havuz,
  SABR kazanınca token).
