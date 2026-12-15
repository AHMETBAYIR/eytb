# 79: Saat doğrulama — sunucu `Date` üst sınırı, doğrulanmış gün, PIN vanası

**What to build:** Güvenilir saatin üst sınırını mevcut HTTPS yanıtlarının `Date` başlığıyla
sınırla; yeni gün yalnız doğrulanmış zamanla açılsın; çevrimdışı evler için PIN korumalı
"Saati doğrulanmış say" vanası eklensin (ADR-0012(b)(c)(d)).

**Blocked by:** — (çocuk cihazı kurulumundan önceki sıranın 4. maddesi: saat işi; ticket 78 ile
aynı tur)

**Status:** backlog

## Neden

Yeniden başlatma köprüsü duvar saatine güveniyor; uygulama gözlemleyemeden saat ileri alınıp
cihaz yeniden başlatılırsa yeni bir günlük bütçe/pencere açılabiliyor
(`docs/research/ticket-08-budget-accounting.md` §4.1). `0e24f1f` yalnız geri gitme hatasını
düzeltti; ileri saat açığı açık. Uygulama zaten YouTube'a HTTPS istekleri yapıyor; her yanıtın
`Date` başlığı gerçek zamanı taşır. **Yeni ağ isteği yok, yeni veri toplama yok.**

## Kural

- Güvenilir saat, doğrulanmış sunucu zamanını **geçemez**.
- Doğrulama/ayar **tüketilmiş süreyi asla iade etmez**; güvenilir saat **asla sunucu zamanının
  ötesine taşınmaz**.
- **Yeni gün yalnız doğrulanmış zamanla açılır.** Zaman doğrulanana kadar günlük bütçe
  yenilenmez; program penceresi **son doğrulanmış güne** göre değerlendirilir. Çevrimiçiyken
  doğrulama saniyeler içinde düzelir.
- **PIN vanası:** "Saati doğrulanmış say" eylemi yalnız ebeveyn modunda (PIN arkasında) ve
  yalnız zaman doğrulanmamışken görünür; kullanımı denetim kaydına yazılır.

## Uygulama sırası (test-first)

1. Önce `:policy`'de saf JVM testleri kırmızı yazılır. Sunucu zamanı kaynağı bir **arayüzdür**;
   testler sahte (fake) kaynakla koşar, Android tipi yoktur (`:policy` Android'siz kalır).
2. Yeşile getirilince uygulama bağlantısı yapılır (mevcut HTTPS yanıtından `Date` başlığını
   okuyan kaynak; ek istek yok).

## Açık sorular (uygulama detayı ticket'ta)

- `Date` başlığının saniye çözünürlüğü ve ağ gecikmesi için tolerans ne? (Saat dilimi/format
  farkı?)
- Başlığı hangi bileşen gözlemler? Yanıt başlıkları bugün `HttpFetcher`/`HttpsFetcher`
  sözleşmesinden geçiyor mu, taşınacak mı?
- Defterle etkileşim: doğrulama mevcut çıpayı nasıl günceller, döngü sayacına nasıl yansır?
  Sınırlar yukarıdaki iki sert kural.
- Zaman doğrulanmamışken çocuk ve ebeveyn ekranında ne görünür?
- Vana hangi anı doğrulanmış sayar (duvar saatinin şu anı mı, son doğrulanmış gün mü)? Vana
  kullanımı denetim kaydında nasıl görünür?
- "Son doğrulanmış gün" yeniden başlatma ve süreç ölümünde nasıl saklanır?
- Sunucu `Date` başlığı son doğrulanmış zamandan geri gelirse ne olur?
- Hangi isteklerin `Date` başlığı sayılır (yalnız 2xx? hata yanıtları? yönlendirmeler?)?

## Kabul

- [ ] `:policy` testi: `sunucu zamani guvenilir saatin ust siniri` — duvar saati ileri sıçrasa da
      güvenilir saat doğrulanmış sunucu zamanını geçmez.
- [ ] `:policy` testi: `dogrulanmamis zamanda yeni gun acilmaz` — bütçe yenilenmez.
- [ ] `:policy` testi: `dogrulanmamis zamanda pencere son dogrulanmis gune gore degerlendirilir`.
- [ ] `:policy` testi: `dogrulama tuketilmis sureyi iade etmez`.
- [ ] `:policy` testi: `vana yalniz dogrulanmamisken ve pin arkasinda gorunur` + denetim kaydına
      yazılır.
- [ ] `:policy` testi: `yeni gun dogrulanmis zamanla acilir` / çevrimiçi düzeltme senaryosu
      (fake kaynak sonradan doğrular).
- [ ] Uygulama bağlantısı: ek ağ isteği yok — mevcut istek sayısı değişmez; yeni izin/veri
      toplama yok.
- [ ] Cihaz kanıtı: `op offline on` → yeni gün açılmıyor, zaman doğrulanmamış görünüyor, vana
      yalnız o zaman görünür; `op offline off` → saniyeler içinde düzeliyor; vana denetim kaydına
      düşüyor. Uçak modu yasak (AGENTS.md).
