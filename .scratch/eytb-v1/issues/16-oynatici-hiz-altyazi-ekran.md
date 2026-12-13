# 16: Oynatıcı ekstraları — hız, altyazı varsayılanı, ekranı açık tut

**What to build:** İstemcilerdeki gibi oynatma hızı (tek dokunuşla), altyazıyı varsayılan açma seçeneği, ve izlerken ekranın kapanmaması.

**Blocked by:** 07 (oynatıcı)

**Ön çalışma:** `docs/briefs/16.md` — uygulamadan önce oku (dosya haritası, kopyalanacak
kaynak satırlarıyla, riskler, açık sorular).

**Görsel hedef:** `docs/design/flow-player-reference.md` — `Oynatıcı Ayarları` sayfası, turuncu bölüm etiketleri, `#303030` kartlar, kırmızı anahtar.

**Status:** ready-for-agent

> **TICKET 30'A DEVREDİLDİ.** Altyazı menüsü ve hız seviyeleri, Flow oynatıcısının birebir kopyası
> içinde yapılıyor (ürün sahibi: "direkt kopyası olsun"). Bu ticket'ta **iş yapma**; sadece
> 30'un kapsadığını doğrula ve raporunda "30 kapsadı" yaz.


**Kısmen yapıldı:** Kısmen: oynatma hızı var — görünür '1×' hapı, 1×→1,25×→1,5×→2×, `setPlaybackSpeed` ile gerçekten uygulanıyor, oturum boyunca korunuyor. Eksik: altyazı aç/kapa + kanal seçimi, 'varsayılan açık' tercihi.

- [ ] Oynatma hızı **tüm seviyeler**: 0,5× · 0,75× · 1× · 1,25× · 1,5× · 1,75× · 2× (D7), oynatıcıdan tek dokunuşla
- [ ] Altyazı tercihi **profil başına DEĞİL**, global (D9) — dil tercihi çocuğa özgü değil, cihaz ayarı
- [ ] İndirilen videoda altyazı yok — kabul (D10), indirme sayfasında yazılır
- [ ] Hız seçimi video değişince korunur; varsayılan 1×
- [ ] Altyazı açık/kapalı ve kanal seçimi; "varsayılan açık" tercihi ayarlarda
- [ ] Oynatma sırasında ekran kapanmaz (yalnızca oynatırken)
- [ ] Hiçbiri bütçe/kapı davranışını değiştirmez

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.
