# `preprocessed_player` disk kalıcılığı + kuyruk ön-hazırlama

## Bağlam

ADR-0018 hız önbellekleri **bellek içiydi**: süreç ölümünde ~2.9 MB `preprocessed_player`
kayboluyor, ilk yedek çözüm WebView'da player'ı baştan ayrıştırıyordu (~0.6–3 s). Ayrıca
kuyrukta sıradaki video yalnız sırası geldiğinde çözülüyordu (ilk kare gecikmesi).

## Karar

- `PreprocessedStore` arayüzü (`:data-extractor`, saf): `load(key)` / `save(key, text)`;
  varsayılan `None`. `YoutubeNsigSolver` player değişince anahtarı `sha256(playerJs)` yapar,
  `preprocessed`'u önce depodan yükler, yeni `preprocessed_player` üretince depoya yazar.
  Bozuk/eski blob tam player'a düşer ve tazelenir; anahtar player içeriği değişince kendiliğinden
  değişir (eski dosya kullanılmaz).
- `:app` uygulaması `FilePreprocessedStore(filesDir/yt-preprocessed)` verir; atomik yazım
  (`.tmp`→rename), en yeni **2** dosya tutulur.
- **Kuyruk ön-hazırlama**: `PlaybackQueue.peekAfterCurrent()`; `PlaybackService` başarılı bir
  kuyruk öğesi başlatınca `PlaybackRuntime.prewarmOrNull()` kancasını sıradaki kimlikle çağırır.
  `:app` kancası: veri tasarrufu kapalı ve çevrimdışı değilken ayrı `eytb-prewarm` iş
  parçacığında `content.streams(VideoId(id))` — **kapıdan geçen** bir çağrı; karar/atlamayı
  değiştirmez, ikinci karar noktası doğurmaz (ADR-0001). Veri tasarrufu açıkken veya çevrimdışı
  bayrakta yapılmaz (embedded + player indirmesi birkaç MB).

## Test / ölçüm

- `YoutubeNsigSolverTest` +2: yeni solver aynı store + aynı player → script
  `"type":"preprocessed"` ve blob ile gider, tam player gönderilmez; farklı player ayrı anahtar.
- `FilePreprocessedStoreTest` 3: yaz/oku, en fazla 2 dosya (en eski elenir, `.tmp` kalmaz),
  boş blob yüklenmez.
- `PlaybackQueueTest` +1: `peekAfterCurrent` sıradakini verir, son öğede `null`.
- Disk kazancı birim düzeyinde kanıtlı; cihazda soğuk/sıcak ölçüm bir sonraki sürüm turunda
  (2. süreç başlatma) alınmalı.
