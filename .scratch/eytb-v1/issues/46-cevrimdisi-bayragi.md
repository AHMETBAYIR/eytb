# 46: `op offline` — uygulama içi çevrimdışı bayrağı

**What to build:** Debug köprüsüne `op offline on|off`: uygulamanın ağ katmanı (`HttpFetcher`)
hata döndürür, cihazın radyosu **dokunulmaz**.

**Status:** ready-for-agent

## Neden

Çevrimdışı davranışı test etmenin bugünkü yolu uçak moduydu — ve o yol **kendi kendini
vuruyor**: ajanın model bağlantısı da ağdan geçtiği için radyoyu kapatınca ajan ölür, üstelik
uçak modu açık kalır (bir kez iki ajanı öldürdü ve "ağ bozuk" diye yanlış teşhis kondu).

Ayrıca cihazın sistem ayarlarını değiştirmek, sahibinin cihazında izinsiz ayar değiştirmektir.

## Kural

- Bayrak yalnız **debug** derlemesinde (`app/src/debug/`), release'te yok.
- `on` iken: `HttpFetcher` (ve indirme hattı) **anında** hata döndürür — zaman aşımı beklemez,
  böylece test dakikalar değil saniyeler sürer.
- `off` iken: normal davranış; bayrak **süreç ölümünde sıfırlanır** (kalıcı değil — unutulup
  "ağ bozuk" sanılmasın).
- `dump` çıktısında `offline:true|false` görünür ki kanıt tek bakışta okunsun.

## Kabul

- [ ] `op offline on` → feed/arama/oynatma ağ hatası veriyor, uygulama çökmüyor
- [ ] `op offline off` → her şey normale dönüyor
- [ ] `dump` içinde `offline` alanı var
- [ ] Test: bayrak açıkken `HttpFetcher` çağrısı ağa **hiç çıkmıyor** (sahte fetcher sayacı)
- [ ] Release derlemesinde bu op **yok**
