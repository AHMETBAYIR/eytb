# Hız önbellekleri: kalite değişimi ve geçişleri hızlandırma

## Bağlam

Ölçülen hazırlama süreleri (OnePlus Android 16, debug):

- **Normal yol (DASH) kalite değişimi**: `streams(video, option)` her seferinde
  `StreamInfo.getInfo` çalıştırıyordu — soğuk extraction 1,63 sn (13:56:47.869 → 49.494).
- **Yedek yol (HLS) kalite değişimi**: `WebEmbeddedPlayer.fetch` her seferinde embed sayfası +
  2 MB player JS + player POST + master manifest + `n` çözümü (2 solver çağrısı) tekrarlıyordu —
  ölçülen 1,68 sn (13:32:49.654 → 51.325).
- **`n` çözümü**: yt-dlp-ejs player JS'i (2 MB) her çözümde baştan ayrıştırıyordu; cihazda
  solver çağrısı 522–671 ms.

## Karar — dört önbellek

1. **`YoutubeNsigSolver` — player başına `preprocessed` + çözülmüş `n` önbelleği**
   - İlk çözüm `output_preprocessed:true` ile istenir; yanıttaki `preprocessed_player`
     (~2,8 MB) saklanır. Sonraki çözümler `type:"preprocessed"` ile gider: player JS'i 2 MB
     baştan ayrıştırılmaz (node: 0,8 sn → 0,2 sn; cihaz WebView: ~550–670 ms → **223 ms**).
   - Çözülmüş `n` değerleri (ham → çözülmüş) aynı player sürümünde saklanır; aynı değer bir
     daha çözülmez. Player JS parmak izi (`uzunluk` + `hashCode`) değişince ikisi de sıfırlanır.
     `preprocessed` bozuksa tam player yoluna tek seferlik geri dönülür.
   - Bellek: ~2,8 MB (tek oyuncu sürümü için).
2. **`WebEmbeddedPlayer` — player JS önbelleği (`jsUrl` → metin, son 2 URL)**
   - YouTube player JS'i bir oturumda aynı kalır (`jsUrl` sürüm hash'ı taşır);
     yedek videolar arasında geçişte 2 MB indirme tekrarlanmaz.
3. **`NewPipeContentSource` — Embedded yedeği önbelleği (video başına, TTL 10 dk, LRU 4)**
   - Aynı videonun kalite değişimi / kısa süreli tekrar oynatması embed sayfası + player JS +
     player isteği + `n` çözümünü tekrarlamaz; doğrudan önbellekteki `Embedded`'dan
     `VideoStreams` üretilir.
   - `nsig` haritası paylaşılır (`completeNsig` yeni değerleri oraya ekler); çözülmüş varyant
     playlist'leri `checkedPlaylists` kümesinde tutulur — ikinci kez indirilmez.
     `VideoStreams.hlsNsig`'e **anlık görüntü** (`toMap()`) verilir.
   - `streams()` en başta `cachedEmbedded(video)`'ya bakar: gated (oturum kapısı) videoda
     kalite değişimi extractor'a da gömme istemci akışına da hiç dönmez.
4. **`NewPipeContentSource` — `StreamInfo` önbelleği (video başına, TTL 2 dk, LRU 2)**
   - Aynı videoda kalite değişimi extraction'ı (watch sayfası + API) tekrarlamaz; seçim ve
     DASH manifestleri önbellekteki `StreamInfo`'dan yeniden üretilir.

## Kapı ve tazelik

- Önbellekler `NewPipeContentSource` içindedir, yani **kapının altında**: `GatedContentSource.streams`
  her çağrıda `delegate.streams` sonucunun `channelId`'siyle `policy.decide`'ı yeniden sorar
  (ADR-0001 korunur). Önbellek yalnız aynı `VideoStreams`'i yeniden üretir.
- TTL'ler URL ömründen (~6 sa) çok kısa: taze adres varsayımı korunur. Süresi dolmuş adres
  senaryosu ADR-0016'nın yenilemesidir (TTL dışı → taze çözümleme).
- Test için `nowMs` enjekte edilebilir (`NewPipeContentSource(nowMs = { … })`).

## Ölçüm (cihaz, 2026-12-15, debug)

| Durum | Önce | Sonra |
|---|---|---|
| Yedek (HLS) kalite değişimi | 1,68 sn | **0,20 sn** (203 ms; solver çağrısı yok) |
| Normal (DASH) kalite değişimi | 1,63 sn (soğuk extraction) | **5 ms** (StreamInfo önbelleği) |
| `n` çözümü (solver çağrısı) | 522–671 ms | **223 ms** (preprocessed, tek çağrı) |
| Süreçte ilk yedek video (soğuk) | — | 3,13 sn (WebView ilk kurulum + `preprocessed` 2,9 MB çıktı) |
| Sonraki yedek video (sıcak) | — | ~1,4–2,2 sn (ağ ağırlıklı; solver 223 ms, player JS yeniden inmez) |

## Consequences

- `YoutubeNsigSolver`: `solve()` artık `@Synchronized`; `solved`/`preprocessed` alanları.
  Testler: `YoutubeNsigSolverTest` (+4: preprocessed ikinci tur, aynı n tekrarı, player
  değişimi sıfırlama, bozuk preprocessed geri dönüşü).
- `WebEmbeddedPlayer`: `playerJsCache` (son 2).
- `NewPipeContentSource`: `CachedEmbedded`, `embeddedCache`, `streamInfoCache`,
  `cachedEmbedded`/`rememberEmbedded` (internal, testli), `buildEmbeddedStreams`.
  Testler: `StreamsCacheTest` (TTL + LRU). data-extractor 97/0, toplam 1143/0.
- Bilinen sınır: `preprocessed` yalnız bellektedir; uygulama süreci yeniden başlayınca ilk
  yedek video `preprocessed`'i yeniden üretir (~0.4 sn ek). Disk kalıcılığı (jsUrl anahtarlı)
  istenirse ayrı iş.
