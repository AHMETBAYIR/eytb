# Bayat sunucu zamanı güvenilir saati geri çekemez

## Bağlam

Cihaz loglarında `saat düzeltmesi: ServerCorrection` satırları **±24 saat zıplıyordu**:

```
13:10:38.976  ServerCorrection(by=PT24H46M41.207S)
13:10:39.144  ServerCorrection(by=PT-24H46M41.832S)   (168 ms sonra)
```

İki satır birbirinin neredeyse negatifi: bir yanıtın `Date` başlığı ~1 gün **geride**
(CDN/önbellek/saat sapması) geliyordu; diğeri gerçek zamanı veriyordu. `ServerTime.kt`
gözlemcisi her yanıtın `Date`'ini `TrustedClock.observeServerTime`'a besliyor. Eski davranış
`trusted = server` idi: **bayat** bir `Date` güvenilir saati ~1 gün **geri çekiyordu** (bir
sonraki gerçek yanıt geri ileri alıyordu). Aradaki pencerede doğrulanmış gün geriye gidebilir,
`dayChanged` yanlış hesaplanabilir, bütçe döngüsü karışabilirdi — güvenilir saatin tüm amacı
geri gitmemesidir (ADR-0012).

## Karar

`TrustedClock` **monoton bir sunucu zamanı tabanı** tutar: `lastServerSeen` — şimdiye dek
görülen en büyük sunucu zamanı.

- `observeServerTime(server)`: `server < lastServerSeen − tolerance` ise gözlem **bayattır**;
  hiçbir durum değişmez (`trusted`, `lastValidatedAt`, `lastServerSeen`), `ServerObservation`
  `stale = true / anomaly = null / correctedBy = ZERO / dayChanged = false` döner.
- Tolerans (2 sn) yalnız ağ sırası karışması/truncation içindir; yanıtlar eşzamanlı
  geldiğinde birbirinden birkaç saniye geride olabilir.
- Gerçek zamanlı yanıtlar (`server >= lastServerSeen` ya da tolerans içi) eskisi gibi işlenir:
  duvar saati hilesiyle ileri taşınmış `trusted` sunucu zamanına **çekilir** (üst sınır kuralı
  korunur); `lastServerSeen` yalnız büyür.
- Ebeveyn vanası (`trustParentValidation`) tabanı değiştirmez — vana bir güven onayıdır, sunucu
  gözlemi değil.
- **Kalıcılık**: taban `ParentStore.clock_server_seen`'de tutulur (`clockServerSeen()` /
  `saveClockServerSeen`). Uygulama kabul edilen gözlemde, değer öncekinden 60 sn'den fazla
  ilerlediyse saniyeye yuvarlanmış hâli yazar (en çok dakikada bir disk yazımı). Süreç
  yeniden başlarken `fromAnchor`/`fresh` `lastServerSeen` parametresiyle alır; ilk yanıt da
  bayatsa yok sayılır. Sıfırlama (`wipeForGood`) tüm `prefs`'i sildiği için anahtar da gider.

## Sonuçlar

- `policy/TrustedClock.kt`: `lastServerSeen` alanı, `ServerObservation.stale`, `fromAnchor`/
  `fresh` parametresi; bayat gözlemde erken dönüş.
- `app/ParentStore.kt`: `clock_server_seen` anahtarı + okuyucu/yazıcı.
- `app/AppContainer.kt`: açılışta tabanı yükler; kabul edilen gözlemde (60 sn eşiğiyle) yazar;
  bayat gözlemi `Log.d` ile not düşer (normal `saat düzeltmesi` logu çıkmaz).
- Testler: `policy/StaleServerTimeTest` (5): bayat gözlem saati geri çekmez/anomali üretmez,
  doğrulanmış günü geri almaz, tolerans içi geri sapma kabul edilir, bayattan sonra taze gözlem
  işlenir, süreç yeniden başlarken taban korunur. `:policy:test` 78/0.
- Cihaz kanıtı: bayat `Date` seyrek (CDN/önbellek) olduğu için düzeltme sonrası cihazda
  zorlanmadı; mekanizma birim testli, gözlem logu (`EytbTime`) geçici tanı için kullanıldı ve
  kaldırıldı. Normal akışta (tüm `Date`'ler tutarlı) davranış değişmez.
