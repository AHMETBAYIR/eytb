# Canlı yayın: hangi üretici gerçekten çalışıyor (ticket 37)

**Durum.** Ölçüm notu. Tarih: **2026-12-13**. Kaynak: `NewPipeExtractor v0.27.1` (JAR:
`~/.gradle/caches/…/NewPipeExtractor-v0.27.1.jar`, `javap` ile imzalar doğrulandı) + gerçek
YouTube yanıtları (ayrıntılar aşağıda). Kod: `:data-extractor/StreamRouting.kt`,
`:data-extractor/DashManifests.kt`, `:playback/StreamSources.kt`.

## Ticket'ın varsayımı ve ölçümün cevabı

Ticket "canlı için `YoutubeOtfDashManifestCreator` hazır, yönlendirmek yeter" diyordu.
**Ölçüm bunu çürüttü.** İki DASH üreticisi de akışın **ilk** parçasını ister (`&sq=0`):

| İstek | Sonuç |
|---|---|
| `GET <taban akış URL>` (canlı, Sky News) | **200**, `Content-Type: video/mp4` |
| `GET <taban>&sq=0&rn=0` | **404** |
| `GET <taban>&sq=<head−2>&rn=1` | **200**, 181 689 bayt |
| `GET <taban>&sq=<head−1000>&rn=1` | **200**, 251 811 bayt |

Yanıt başlıkları (canlı uç): `X-Head-Seqnum: 803623`, `X-Head-Time-Millis: 4006 867 459`
(yayın ~46 gündür açık), `X-Segment-Lmt: 406`.

Sonuç: `sq=0` **artık sunulmuyor**. `YoutubeOtfDashManifestCreator.fromOtfStreamingUrl` ve
`YoutubePostLiveStreamDvrDashManifestCreator.fromPostLiveStreamDvrStreamingUrl` bu yüzden
çalışan bir yayında hiçbir zaman manifest üretemiyor (ikisi de `sq=0`'ı zorunlu tutuyor;
ikincisi ayrıca yanıt **200** olmadan `X-Head-*` başlıklarını okumuyor).

Extractor'ın kendi yorumu da bunu doğruluyor:
- `YoutubeOtfDashManifestCreator` KDoc: "OTF akışlar **videolarda** bulunur; çoğunlukla az
  izlenen ya da yeni normal videoya dönüştürülmüş yayınlar."
- NewPipe uygulaması (`PlaybackResolver.createYoutubeMediaSource`): canlı için
  `ResolverException("DASH manifest generation of YouTube livestreams is not supported")`.

## Kullanılan yol

| Tür | Teslim | Üretici |
|---|---|---|
| `LIVE_STREAM` | ne olursa olsun | **HLS** — `StreamInfo.getHlsUrl()` → Media3 `HlsMediaSource` |
| `POST_LIVE_STREAM` | `DASH` | `YoutubePostLiveStreamDvrDashManifestCreator` |
| `VIDEO_STREAM` | `DASH` (OTF biçimli video) | `YoutubeOtfDashManifestCreator` |
| `VIDEO_STREAM` | `PROGRESSIVE_HTTP` | `YoutubeProgressiveDashManifestCreator` (bugünkü yol) |

Canlı HLS manifesti doğrulandı (aynı gün, aynı yayın): `GET <hlsUrl>` → **200**, 12 290 bayt,
gövde `#EXTM3U` + `#EXT-X-INDEPENDENT-SEGMENTS` + varyant listesi, `playlist_duration/3600`
(1 saatlik DVR penceresi). Media3 HLS'i canlı oynatıyor: kayan pencere, canlı uçtan devam,
manifest yenileme — elle canlı altyapı yok.

## Cihazda elde edilen kanıt (2026-12-13 20:14)

Geçici olarak allowlist'e NASA eklendi (`UCLA_DiR1FfKNvjuUpBHmylQ`), sonra **kaldırıldı**.
Debug köprüsü (ekran dokunuşu yok — AGENTS.md "tap değil, debug köprüsü"):

```
am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op live --es video zY-ep8L9KGQ
```

```json
{"video":"zY-ep8L9KGQ","channel":"UCLA_DiR1FfKNvjuUpBHmylQ","isLive":true,"hls":true,
 "hlsCode":200,"hlsFirst":"#EXTM3U #EXT-X-I","ranges":false,"downloadable":false,
 "duration":0,"videoItag":244,"audioItag":140,"options":0}
```

Okunuşu: kapıdan geçen DTO **canlı** diyor, extractor'ın HLS manifesti **gerçekten sunuluyor**
(200 + `#EXTM3U`), bayt aralığı **yok** (canlıda segment tabanlı), indirme **sunulmuyor**,
kalite menüsü **yok** (tek varyant listesi HLS'in kendi).

## Kayıtlı satırlar (offline test)

`data-extractor/src/test/resources/live/observed.tsv` — `StreamInfo`'dan okunan gerçek türler
(5 canlı, 3 normal video). `StreamRoutingTest` bunları yorumlamadan yönlendirmeye verip
kaydedilen beklentiyle karşılaştırıyor. `LiveChannelFixtureTest` ise **kayıtlı kanal
yanıtından** canlı sekmesini ayrıştırıyor (`live/channel-{1,2}.json`, Sky News).

## Ölçülemeyenler (dürüst sınırlar)

- `POST_LIVE_STREAM` (yayın bitti, DVR penceresi açık): o gün hiçbir kanalda yakalanamadı
  (pencere birkaç saat). Kural upstream koddan; DVR dalı yalnız tablo testiyle kilitli.
- OTF biçimli (`DASH`) **video**: incelenen videoların hepsi `PROGRESSIVE_HTTP`'ti. Aynı
  şekilde yalnız tablo testi var.
- Canlı yayının **oynatıcı ekranı** cihazda görüntülenemedi: cihazın sahibi o sırada cihazı
  kullanıyordu ve kanıt için gezinmek dokunuş isterdi (AGENTS.md: tap döngüsü yasak, cihazın
  sahibi onu kullanıyor). Kanıt bu yüzden veri yolundan (yukarıdaki JSON) alındı.
