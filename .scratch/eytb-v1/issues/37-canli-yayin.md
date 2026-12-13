# 37: Canlı yayın desteği

**What to build:** Canlı yayınlar **artık destekleniyor** (ürün sahibi kararı: *"live videos is
allowed"*). Önceki "kapsam dışı" kararı geri alındı.

**Blocked by:** 07 (oynatıcı), 36 (kanal sayfası — Canlı sekmesi)

**Status:** ready-for-agent

## Neden yapılabilir (elimizde hazır)

`NewPipeExtractor v0.27.1` JAR'ında canlı için **hazır üreticiler var**:

```
YoutubeOtfDashManifestCreator        ← OTF (canlı) manifest
YoutubePostLiveStreamDvrDashManifestCreator  ← yayın bittikten sonraki DVR
```

`StreamInfo.isLive` bayrağı da extractor'da mevcut. Yani "elle canlı altyapı yazmak" gerekmiyor —
**mevcut üreticiyi doğru yola bağlamak** yeterli.

## Kapsam

- [ ] `:gate` `VideoSummary`/oynatma paketinde `isLive` alanı (ekleme, varsayılan `false`)
- [ ] `:data-extractor` canlıda `YoutubeOtfDashManifestCreator` kullanır; yayın bitmişse DVR üreticisi
- [ ] Oynatıcı canlıda: **seek yok** (scrubber gizli), **hız kontrolü yok**, "canlıya dön" düğmesi
      (geriden izliyorsa), süre yerine `CANLI` rozeti
- [ ] **İndirme yok**: canlı video indirilemez, indirme düğmesi gizli (sunulup hata vermek olmaz)
- [ ] Bütçe **aynı** işler: canlı izlemek süre harcar; canlıda bütçe dolunca oynatma durur
- [ ] Kanal sayfasında **Canlı** sekmesi; canlı yayın `CANLI` rozetiyle işaretli
- [ ] Yayın bittiğinde: tek satır "yayın sona erdi", oynatma durur (sessiz donma yok)
- [ ] Politika: canlı da **kapıdan** geçer — allowlist dışı kanalın canlısı açılmaz (ADR-0001)
- [ ] Test: canlı DTO ayrıştırma (kayıtlı yanıt), "canlıda seek yutulur", "canlı indirilemez"

## Bilinçli sınırlar

- Canlı sohbet **yok** (kapsam dışı; Flow'da var ama ürünümüzde karşılığı yok)
- Düşük gecikmeli (LL-HLS) özel yollar **yok** — extractor ne verirse o
- Yaş kısıtlı/üyelik gerektiren yayınlar **desteklenmez** (kimlik doğrulama yok) — "zarif ret"
