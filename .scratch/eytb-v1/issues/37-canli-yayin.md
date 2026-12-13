# 37: Canlı yayın desteği

**What to build:** Canlı yayınlar **artık destekleniyor** (ürün sahibi kararı: *"live videos is
allowed"*). Önceki "kapsam dışı" kararı geri alındı.

**Blocked by:** 07 (oynatıcı), 36 (kanal sayfası — Canlı sekmesi)

**Status:** done (canlı yol cihazda doğrulandı; oynatıcı ekranı görüntüsü alınamadı — aşağıya bakınız)

## Ölçülen gerçek: canlı **HLS** ile oynuyor (ticket'ın varsayımı yanlıştı)

Uygulama sırasında ölçüldü: her iki DASH üreticisi de `&sq=0` istiyor; **çalışan bir yayında
`sq=0` 404 dönüyor** (head'e yakın `sq` 200 dönüyor). Yani OTF/DVR üreticileri canlı yayında
kullanılamıyor. Çözüm:

| Durum | Yol |
|---|---|
`LIVE_STREAM` | **HLS** (`StreamInfo.getHlsUrl()`, 200 + `#EXTM3U`, ~1 saat pencere), `HlsMediaSource` |
`POST_LIVE_STREAM` | `YoutubePostLiveStreamDvrDashManifestCreator` (DVR, çalışıyor) |
`VIDEO_STREAM` + DASH | `YoutubeOtfDashManifestCreator` |
`PROGRESSIVE_HTTP` | bugüne kadarki yol |

Yeni bağımlılık: `media3-exoplayer-hls` (**Apache-2.0** — GPL-3 ile uyumlu, checksum eklendi).

## Neden yapılabilir (elimizde hazır) — **ÖLÇÜMLE DÜZELTİLDİ**

`NewPipeExtractor v0.27.1` JAR'ında iki ilgili üretici var:

```
YoutubeOtfDashManifestCreator                ← OTF biçimli VİDEO (canlı değil)
YoutubePostLiveStreamDvrDashManifestCreator  ← yayın bittikten sonraki DVR
```

Bu ticket'ın ilk varsayımı ("birincisi canlıyı üretir") **yanlıştı**. Ölçüm
(`docs/research/ticket-37-live.md`): iki üretici de akışın **ilk** parçasını ister (`&sq=0`);
saatlerdir açık bir canlı yayında o parça artık sunulmuyor (**404**), canlı ucun yakınındaki
`sq` değerleri ise 200 dönüyor. Extractor'ın canlı için verdiği şey **HLS manifesti**
(`StreamInfo.getHlsUrl()`, 200 + `#EXTM3U`, 1 saatlik pencere) — Media3 onu canlı oynatıyor.
`StreamInfo.isLive` diye bir alan da yok; canlı, `StreamType.LIVE_STREAM` ile anlaşılıyor.
Yani "elle canlı altyapı yazmak" yine gerekmedi, ama **doğru yol HLS**.

## Kapsam

- [x] `:gate` `VideoSummary`/oynatma paketinde `isLive` alanı (ekleme, varsayılan `false`)
- [x] `:data-extractor` canlıda **HLS** (ölçüm: DASH üreticileri çalışan yayında `sq=0`
      bulamıyor, HTTP 404); yayın bitmişse DVR üreticisi — `docs/research/ticket-37-live.md`
- [x] Oynatıcı canlıda: **seek yok** (scrubber gizli), **hız kontrolü yok**, "canlıya dön" düğmesi
      (geriden izliyorsa), süre yerine `CANLI` rozeti
- [x] **İndirme yok**: canlı video indirilemez, indirme düğmesi gizli (sunulup hata vermek olmaz)
- [x] Bütçe **aynı** işler (muhasebe `:app`'te, duvar saatiyle; canlıda değişen bir şey yok)
- [x] Kanal sayfasında **Canlı** sekmesi; canlı yayın `CANLI` rozetiyle işaretli
- [x] Yayın bittiğinde: tek satır "yayın sona erdi", oynatma durur (sessiz donma yok)
- [x] Politika: canlı da **kapıdan** geçer — allowlist dışı kanalın canlısı açılmaz (ADR-0001)
- [x] Test: canlı DTO ayrıştırma (kayıtlı yanıt), "canlıda seek yutulur", "canlı indirilemez"

## Uygulama notu (2026-12-13)

- **Cihazda canlı yol kanıtlandı** (geçici olarak allowlist'e NASA eklendi, sonra kaldırıldı):

  ```
  am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op live --es video zY-ep8L9KGQ
  → {"isLive":true,"hls":true,"hlsCode":200,"hlsFirst":"#EXTM3U #EXT-X-I",
     "ranges":false,"downloadable":false,"options":0,...}
  ```

- **Oynatıcı ekranı görüntüsü alınamadı**: o sırada cihazın sahibi cihazı kullanıyordu ve
  oynatıcıya gitmek dokunuş isterdi (AGENTS.md: "tap değil, debug köprüsü"; tap döngüsü yasak).
  Uydurma yok — ekran görüntüsü yerine yukarıdaki veri-yolu kanıtı ve fixture testleri var.
- Bilinen sınırlar: canlı sohbet yok; DVR penceresi dışına (1 saatlik pencere) catch-up yok;
  canlı yayın **izleme geçmişine yazılmaz** (konum bir sahne değil, canlı ucun gecikmesi);
  segment tabanlı DVR/OTF kayıtları **indirilemez** (indirme hattı `Range` ile tek dosya).

## Bilinçli sınırlar

- Canlı sohbet **yok** (kapsam dışı; Flow'da var ama ürünümüzde karşılığı yok)
- Düşük gecikmeli (LL-HLS) özel yollar **yok** — extractor ne verirse o
- Yaş kısıtlı/üyelik gerektiren yayınlar **desteklenmez** (kimlik doğrulama yok) — "zarif ret"
