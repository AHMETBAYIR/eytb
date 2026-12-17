# Açılış ve seek gecikmesi: CLOSEST_SYNC, kısa tampon, ön-ısınma

## Bağlam

Ürün sahibi (2026-12-17): "bizim codec sıralamasından daha önemli şey videoya basar basmaz
açılması veya oynatma çubuğuyla atladığımızda hemen atlaması — yani videoyu oynatmak için
codec'i beklememek." Ölçüm (JVM, 2026-12-16):

- Kaynak çözümleme (extractor → yedek → HLS/SABR seçimi) soğuk 1,4–5,3 sn, önbellekte ~1 ms.
- İlk bayt (init segment / ilk HLS segmenti): ılık 140–290 ms; soğukta **403 + ısınma**
  (birkaç saniye, ADR-0016 ek; `WarmupRetryPolicy` 2 500 ms bekliyordu).
- Media3 `DefaultLoadControl` varsayılanları: oynatma için 1 000 ms, yeniden tamponlama
  sonrası 2 000 ms tampon; `SeekParameters.EXACT` (anahtar kareye değil tam noktaya konumlanır).

## Karar

1. **Intro (codec) değişmez**: `TrackSelector` kodek önceliği (ADR-0035) korunur; "hemen başla"
   için kodek atlanmaz. (İstenirse ayarlardaki ayrı anahtar — ADR-0026 ek.)
2. **Seek**: `ExoPlayer.Builder.setSeekParameters(SeekParameters.CLOSEST_SYNC)` — çubukla
   atlayınca en yakın anahtar kareye anında gider (tam konum sapması birkaç yüz ms–saniye
   olabilir; "hemen atlama" tercih edildi).
3. **Tampon siyaseti** (`PlaybackBufferPolicy`, saf sabitler + JVM testi):
   - min tampon 15 sn (eski 50 sn), max 50 sn aynı;
   - oynatma eşiği **500 ms** (eski 1 000), yeniden tamponlama sonrası **1 000 ms** (eski 2 000);
   - `prioritizeTimeOverSizeThresholds = true` (boyut yerine süre hedefi; takılma azalır).
   `PlaybackService` bunları `DefaultLoadControl.Builder` ile uygular.
4. **Ön-ısınma** (`StreamWarmup`, `:playback`): kaynak çözümlemesi biter bitmez, MediaSource
   kurulurken paralelde tek iş parçacığında (`eytb-warmup`, daemon) ilk 2 KB için `Range:
   bytes=0-2047` GET atılır: DNS/TLS kurulur ve googlevideo ısınması oynatma başlamadan tetiklenir.
   Hedef seçimi saf (`StreamWarmup.target`, JVM testli):
   - HLS: seçilen varyantın ilk segmenti, prefetch playlist metninden `NsigUrls.rewrite` ile (`n`
     çözülmüş adres; prefetch yoksa ısıtma yapılmaz);
   - progressive: dosyanın başı; DASH: video parçasının başı;
   - **canlı** ve **SABR** (POST akışı) için ısıtma yok.
   Sonuç oynatmayı etkilemez; hata yutulur, log yalnız `video=<LogRef> hedef=<etiket> http=…`
   taşır (URL yok). `onDestroy` iş parçacığını kapatır (`shutdownNow`).
5. **"Önce hızlı aç" (ABR) anahtarı** — ADR-0026 ek: ayarlarda isteğe bağlı anahtar; açıkken
   yedek HLS master yanıtında varsayılan `video-auto`.

## Sınırlar ve sonuçlar

- Ön-ısınma **tek uç** ile ilk isteği ısıtır; bir sonraki istek farklı host'a giderse fayda
  sınırlı kalır (ısınma etkisi URL/host bazlı). Paralel ikinci ısıtma bilinçli yok.
- `CLOSEST_SYNC` anahtar kare aralığı büyük videoda (VP9/AV1) birkaç saniye sapma yapabilir;
  kullanıcı geri/ileri ile düzeltebilir. `EXACT`'e dönmek tek satırdır (`PlaybackService`).
- `MIN_BUFFER_MS` 15 sn: zayıf ağda takılma riski `WarmupRetryPolicy`/pull-to-refresh ile
  değil, oynatma eşiği (500 ms) ve max 50 sn ile dengelenir; cihaz ölçümü yapılmalı.
- Testler: `PlaybackBufferPolicyTest`, `StreamWarmupTest` (hedef seçimi + kaynak düzeyi
  kablolama), `PreferAutoQualityTest`, `EmbeddedStreamsTest`. Cihazda açılış/seek süresi
  henüz ölçülmedi (telefon kullanıcıda); doğrulama: `EytbPlayback` loglarında `ön-ısınma:` ve
  `hazır_ms`, seek sonrası `state=3` gecikmesi.
- AGENTS bakımı: Media3 satırı bu iki dosyayı anar.

## Ek (2026-12-17): "Önce hızlı aç" anahtarı `PlaybackRuntime.fastStartEnabled` ile iki aşamaya geçti

Bu ADR'deki `PlaybackBufferPolicy` + `StreamWarmup` + `CLOSEST_SYNC` aynen geçerli. 0.12.8'de
eklenen "Önce hızlı aç" anahtarı (o gün yalnız yedek HLS'te ABR varsayılanıydı) 0.12.10'da
**iki aşamalı hızlı başlangıç** oldu: `PlaybackRuntime.fastStartEnabled` (`:app` `ParentStore`
tercihinden senkronlar) → `PlaybackService` önce `VideoOption.FAST_START_ID` ile çözer, tercih
edilen kaynağı arka planda çözüp canlı konumdan devralır. Ayrıntı: **ADR-0038**.
