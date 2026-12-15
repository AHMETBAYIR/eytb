# Yedek videolarda tek dosyalık (muxed) indirme

## Bağlam

`web_embedded` yedeğinde akışlar itag 18 tek dosyalık progressive (ses + görüntü aynı dosya,
bayt aralığı yok) ya da HLS varyantlarıdır; `downloadOptions` boştu, yedek video indirilemiyordu.
`RangeDownloader` bayt aralığı (`initRange`/`indexRange`) ve MP4 `ftyp/moov/sidx` doğrulaması
zorunlu tutuyor — progressive tek dosya için uygun değil.

## Karar

- `DownloadOption.Kind.MUXED` (`id = "single-<itag>"`, `single-` öneki; `trackCount = 1`) ve
  `TrackKind.SINGLE` (`.s.part`). `DownloadSpec.singleFile`, `from(streams, option)` MUXED
  seçilince **tek izli** spec üretir: `video = streams.video.copy(url = progressiveUrl,
  itag = seçenekten, mimeType = video/mp4, init/indexRange = null, isVideoOnly = false,
  height = seçenekten)`; `progressiveUrl` yoksa fail-closed (`IllegalArgumentException`).
- `SingleFileDownloader`: `Range: bytes=0-0` ile probe; tam dosya `Range: bytes=<have>-` ile
  .part'a akıtılır. 206 + `Content-Range.first == have` → **ekle**; 200 → baştan yaz; 403/404/410
  → `refreshUrl` en fazla 2 kez; 5xx/429 → HTTP_TRANSIENT (part korunur); iptal/yer yok/IO
  sınıfları `DownloadFailure` sözlüğüyle aynı.
- `DownloadPipeline`: `singleUrl` varsa probe/indirme single yoldan; ön kontrol
  `DownloadPreflight.decide(..., singleOnly = true)` yalnız video probunu sayar; commit
  `staging.trackFile(SINGLE)` → `<videoId>.mp4` (mux adı); `discard` single `.part`'ı da siler.
  `DownloadCoordinator` refresh eşlemesi `AUDIO` dışındakiler (VIDEO + SINGLE) için
  `fresh.video.url` kullanır.
- `NewPipeContentSource.buildEmbeddedStreams`: progressive akış varsa (HLS dalında yedek
  olarak da taşınır) `downloadOptions = single-<itag>` (height/bitrate/≈boyut embedded
  formatından; kodek itag 18 için `avc1`). Canlı yedeğinde yine boş.

## Test / ölçüm

- `DownloadSpecTest` +1: MUXED → `singleFile`, `kinds=[SINGLE]`, adres `progressiveUrl`,
  itag seçenekten, `init/indexRange=null`, `isVideoOnly=false`, `height=360`, `optionId=single-18`;
  progressiveUrl yoksa `IllegalArgumentException`.
- `SingleFileDownloadTest` 4: tam dosya iner (`Done 200 000`), probe `Range 0-0`,
  403→refresh yeni adres, iptal `Stopped(CANCELLED)` + part korunur.
- `EmbeddedStreamsTest` güncellendi: yedek `downloadOptions` = `single-18 MUXED 360p avc1`.
- Cihaz (debug, OnePlus Android 16): `op download-options j6F-bXTR2K0` →
  `[{"id":"single-18","kind":"MUXED","codec":"avc1","height":360,"kbps":449,"bytes":16301625}]`;
  `op download j6F-bXTR2K0 --es option single-18` → `EytbDownloadService: indirme bitti:
  v:e8b53f4d READY 16294841 B` (tek dosya `<videoId>.mp4`, 16.3 MB).
