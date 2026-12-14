# 33: İndirmede çözünürlük · kodek · ses-only

**What to build:** İndirme popup'ı bugün **tek** seçenek gösteriyor ("240p · ≈ 667 kB · MP4"),
çünkü kapı videoyu tek çift olarak veriyor (`TrackSelector`: H.264 tercihli, 720p tavan).
Ürün sahibi istedi: **çözünürlük seçimi · kodek seçimi · yalnız ses indirme**.

**Blocked by:** 27 (indirilenler sayfası), 31 (popup)

**Status:** ready-for-agent — ADR-0010 (iz demeti) ile birlikte

## Neden "sadece UI" değil

Seçenek listesi **kapıdan** gelmeli. Aksi hâlde popup, `NewPipeContentSource`'u doğrudan çağırır ve
ADR-0001'in tek yol kuralı delinir: indirilen baytlar, allowlist/bütçe/pencere denetiminden geçmemiş
bir videoya ait olurdu.

## Tasarım

### 1) `:gate` — sayma yüzeyi (ekleme)

```kotlin
data class DownloadOption(
    val id: String,              // kimlik: itag + kodek + çözünürlük (URL DEĞİL)
    val kind: Kind,              // VIDEO_AUDIO | AUDIO
    val codec: String,           // "avc1" | "vp9" | "av01" | "mp4a"
    val height: Int?,            // ses-only'de null
    val bitrateKbps: Int?,
    val approxBytes: Long?,      // Content-Length varsa
)

fun ContentSource.downloadOptions(video: VideoId): List<DownloadOption>
```

`GatedContentSource` bunu **aynı politika denetiminden** geçirir (allowlist + pencere + bütçe durumu;
indirmenin kendisi bütçe harcamaz ama *karar* yine kapıda verilir) ve `Refused` dönerse liste boş gelir.

**Sözleşme:** seçenek **kimlik** taşır, URL taşımaz. URL, indirme anında seçilen kimlikle yine
kapıdan çözülür. Böylece liste bir "izin belgesi" olmaz.

### 2) `:data-extractor` — gerçek listeyi üret

`info.videoOnlyStreams` + `info.audioStreams` (zaten var, `streams()` bunları okuyor).
`TrackSelector`'a **seçim** değil **sıralama** işi eklenir: kodek → çözünürlük → bitrate.

**Kodek gerçeği:** cihazın donanım kod çözücüsü her kodeki açmaz. Bu yüzden:
- **H.264 (avc1)** ve **VP9** listelenir — Media3 bunları yaygın cihazlarda yazılım/donanım çözer.
- **AV1 (av01)** yalnız cihaz `MediaCodecList`'te av01 decoder bildiriyorsa listelenir; bildirmiyorsa
  **hiç gösterilmez** (seçilemeyen bir seçenek göstermek hata olur).

### 3) `:download` — seçilen seçeneği indir

`DownloadSpec.from()` bugün `streams(video)` çiftini alıyor; seçenek kimliğiyle çalışan bir yol eklenir
(`specFor(optionId)`). Ses-only: tek ses akışı indirilir, muxlanmaz (`Transformer` gerekmez), `.m4a`.

### 4) `:app` — popup

Flow'un indirme popup düzeniyle (zaten kopyalandı) üç bölüm:

```
Video
  ● 1080p · avc1 · ≈ 41 MB
  ○  720p · avc1 · ≈ 18 MB
  ○  720p · vp9  · ≈ 14 MB
Ses
  ○  Yalnız ses · mp4a · ≈ 3 MB
İndir · 720p · ≈ 18 MB
```

Seçim anında boyut etiketi güncellenir; "Yalnız ses" seçilirse dosya adı `.m4a` olur.

## Ses-only'nin zincirleme sonucu (bilinçli kabul)

Ses-only indirilen bir dosya **oynatıcıda** açılabilmeli: `StreamSources` bugün video zorunlu sayıyor
olabilir — kontrol edilecek; ses-only'de `videoUrl = null` kabul eden bir yol gerekiyorsa `:playback`
tarafına **ekleme** yapılır (kapı yolu değişmez). Oynatıcı ses-only'de siyah zemin + süre + kontroller
gösterir. Bütçe normal işler (izlemek süre harcar).

## Kabul

- [ ] Popup gerçek seçenekleri gösteriyor (çözünürlük × kodek + yalnız ses), hepsi **kapıdan** geliyor
- [ ] Seçenek listesi URL taşımıyor; indirme anında seçilen kimlik kapıdan yeniden çözülüyor
- [ ] AV1 yalnız cihaz destekliyorsa listeleniyor (desteklenmiyorsa hiç görünmüyor)
- [ ] Yalnız ses: `.m4a` iner, muxlanmaz, oynatıcıda açılır (siyah zemin + kontroller)
- [ ] Kanal allowlist'ten çıkınca **hem** video **hem** ses-only indirmeler oynanamaz (ticket 10 aynen)
- [ ] İndirme bütçe harcamaz; indirileni izlemek harcar (davranış değişmiyor)
- [ ] Test: `TrackSelector`/sıralama (`:data-extractor`, Android'siz), seçenek-kimliği çözümü (`:download`),
      ses-only oynatma yolu (`:playback`), kapı reddi (`:gate`)
