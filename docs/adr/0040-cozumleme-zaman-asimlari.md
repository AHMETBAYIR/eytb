# 0040 — Çözümleme zaman aşımları: 10 sn + okuma zaman aşımında bir kez yeniden dene

Tarih: 2026-12-18 · Durum: Kabul · İlgili: ADR-0038, ADR-0039

## Bağlam

Cihaz logu (2026-12-18 01:12, `oITbYKU5PvE`, 0.12.21): "video açılmıyor" şikâyeti.
`hazırlama başladı` 01:12:51.105; `EytbJs yt-solver` 01:12:52.123 (hızlı HLS
çözümlemesi n-sig'ı çözdü); ardından **30 sn sessizlik**; hızlı çözümleme düştü
(sessizce), tercih edilen çözümleme 01:13:23.580'de SABR olarak hazır oldu (toplam
~32 sn). Kullanıcı 3 sn sonra çıktı; SABR isteği de `sabr.transport_error` aldı.
Aynı video 01:15'te 4 sn'de açıldı — yani YouTube/ağ tarafında tek isteğin takıldığı
geçici bir durumdu.

Kök neden: `HttpsFetcher` varsayılanları `connectTimeout=20 sn`, `readTimeout=30 sn`
ve zaman aşımında **yeniden deneme yok**. Takılan tek bir okuma, hızlı HLS
çözümlemesini 30 sn askıda bırakıp düşürüyor; yedek çözümleme 1 sn'de geliyor ama
kullanıcı 30 sn boş spinner görüyordu. Hızlı çözümleme hatası da loglanmıyordu.

## Karar

1. `HttpsFetcher`: `connectTimeoutMs = 10_000`, `readTimeoutMs = 10_000`.
2. `execute`: ilk istek `SocketTimeoutException` ile düşerse **bir kez** taze bağlantıyla
   yeniden denenir (GET/POST/HEAD; YouTube okuma/sorgu istekleri yan etkisiz; bağlantı
   reddi/DNS gibi hızlı hatalar yeniden denenmez). Böylece takılan istek ~10 sn'de
   bırakılır, ikinci deneme genellikle ~1 sn'de başarılı olur: 32 sn yerine ~11 sn.
3. `prepareSingle` hızlı çözümleme: `NetworkUnavailable` ise bir kez daha hızlı çözümleme
   denenir; yine olmazsa `hızlı başlangıç kaynağı çözülemedi: video=… süre=…ms sonuç=ağ/
   oturum/teknik/ret — tercih edilen çözümleniyor` loglanır (sessiz düşme yok) ve tercih
   edilen çözümlemeye geçilir.

## Sonuç

- Tek takılan istek artık 32 sn değil ~11 sn'de toparlanır; normal açılış (2–4 sn) değişmez.
- Test: `HttpsFetcherTest` gerçek soketli `MiniServer` `/flaky` ucu ile ilk istek takılıp
  ikinci istekte başarılı olmayı doğrular; `FastStartPolicyTest` yeni hızlı-başlangıç
  hata loglarını bekçiler.
