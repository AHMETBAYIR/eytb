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
