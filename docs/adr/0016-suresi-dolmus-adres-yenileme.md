# Süresi dolmuş akış adresinde tek seferlik otomatik yenileme

## Bağlam

YouTube akış adresleri imzalıdır ve `expire` parametresi taşır; ölçülen geçerlilik ~6 saattir
(ticket-07 ölçümü). Video gece boyunca duraklatılır (ya da arka plan ses modunda bekletilir),
sabah oynatılmak istendiğinde googlevideo **HTTP 403 / 404 / 410** döner — bu bir ağ arızası
değil, **zaman aşımıdır**. O güne dek oynatıcı `onPlayerError` yolunda her hataya hata kartı
gösteriyordu ("açılamadı / yeniden dene"); kullanıcı aynı videoyu "yeniden dene"ye basarak
açabiliyordu ama kart gereksizdi.

Tema: ticket 40 kuralı "**otomatik yeniden deneme yok** — her deneme kullanıcı dokunuşuyla
olur; arka planda süren bir döngü günlük bütçeyi boşa yakardı" diyordu. Bu kural genel
hatalar için geçerli kalmalı; süresi dolmuş adres ise farklı bir sınıf.

## Karar

`onPlayerError` yolunda, hata **HTTP 403/404/410** ise (imza süresi dolmuş adres) ve canlı
yayın değilse, **aynı hazırlama neslinde en fazla bir kez** otomatik yenileme yapılır:

- Karar saf kuraldadır: `:playback/UrlRefreshPolicy.shouldRefresh(httpStatus, isLive,
  generation, refreshedGeneration)` (JVM testli).
- Yenileme, `resolveStreams(videoId, startMs, option)` ile **kapıdan** geçer: allowlist,
  bütçe ve pencere bu arada değiştiyse onların kararı uygulanır (`Refused` → `halt`).
- Aynı video, **aynı kalite** (`currentOption` = son seçilen seçenek kimliği) ve **son sağlam
  karedeki konum** (`LastGoodFrame`) korunur; `playWhenReady` hata öncesi değeri korunur.
- Başarılıysa oynatma kullanıcıya kart gösterilmeden kaldığı yerden sürer. Başarısızsa
  (yenilenen akış da hata verirse, ağ yoksa, kapı reddederse) davranış eskisidir: kart ya da
  politika durdurması.
- **Döngü yoktur**: `refreshedGeneration` aynı nesilde ikinci yenilemeyi reddeder; yeni bir
  hazırlama (yeni nesil) yeni bir hak verir. 5xx, ağ yokluğu, kodek/demux hataları bu kurala
  **girmez** — onların kartı doğrudur.

## Consequences

- `PlaybackService`: `currentOption` ve `refreshedGeneration` alanları; `tryRefreshExpiredStreams`
  ve `failRefresh`; `onPlayerError`'da `httpStatus` bir kez hesaplanır ve yenileme tetiği
  hata sınıflandırmasından önce denenir (başarılıysa `publishPlayerFailure` hiç çağrılmaz).
- `playback/UrlRefreshPolicyTest` (5 test): 403/404/410 evet; 5xx/null/408/429 hayır; canlı
  hayır; aynı nesilde ikinci kez hayır; yeni nesilde evet.
- Cihaz kanıtı: URL süresi 6 saat olduğundan gerçek zaman aşımı cihazda beklenerek
  üretilemedi; karar birim testli, akış entegrasyonu dolaylı olarak `:playback:test`
  (193/0) ve `:canary:run` ile korunur. Cihazda kanıtlanan diğer oynatıcı yolları için
  bkz. `docs/v1-kapanis.md`/commit mesajları.

## Ek (2026-12-16): 403 ısınma tekrarı — URL yenilemeden önce

Ölçüm (`docs/research/yt-dlp-study.md` §8.2): `tv_samsung` yanıtındaki taze googlevideo adresleri
yeni bir hostda **ilk istekte 403** verebiliyor; aynı adres ve başlıklarla 3–12 sn sonraki istek 206
dönüyor. Bu zaman aşımı değil, **ısınma** — adresi hemen yenilemek (bu ADR) gereksiz yeniden
çözümleme + oynatma kesintisi demekti. Bu yüzden `onPlayerError` sırası artık:

0. `WarmupRetryPolicy` — hata 403/404/410 ise ve canlı değilse **2500 ms** sonra aynı çözülmüş
   medya **bir kez** yeniden denenir (nesil başına bir hak; yeni hazırlama/durdurma iptal eder).
1. `UrlRefreshPolicy` (bu ADR) — aynı sınıf hata tekrar ederse bir kez yenile.
2. `StreamFallbackPolicy` (ADR-0017) — progressive yedeğe düş.
3. Hata kartı.

2500 ms, ölçülen 3–12 sn'lik gecikmenin tamamını kapsamayabilir; bilinçli olarak kısa tutuldu —
başarısızsa 1. adım devreye girer. Kaynak: `:playback/WarmupRetryPolicy`, `WarmupRetryPolicyTest`.
