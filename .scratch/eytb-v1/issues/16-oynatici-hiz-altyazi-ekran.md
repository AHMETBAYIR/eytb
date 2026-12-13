# 16: Oynatıcı ekstraları — hız, altyazı varsayılanı, ekranı açık tut

**What to build:** İstemcilerdeki gibi oynatma hızı (tek dokunuşla), altyazıyı varsayılan açma seçeneği, ve izlerken ekranın kapanmaması.

**Blocked by:** 07 (oynatıcı)

**Status:** ready-for-agent

**Kısmen yapıldı:** Kısmen: oynatma hızı var — görünür '1×' hapı, 1×→1,25×→1,5×→2×, `setPlaybackSpeed` ile gerçekten uygulanıyor, oturum boyunca korunuyor. Eksik: altyazı aç/kapa + kanal seçimi, 'varsayılan açık' tercihi.

- [ ] Oynatma hızı: 0.5×–2×, oynatıcıdan **tek dokunuşla** erişilir (menü içinde saklı değil)
- [ ] Hız seçimi video değişince korunur; varsayılan 1×
- [ ] Altyazı açık/kapalı ve kanal seçimi; "varsayılan açık" tercihi ayarlarda
- [ ] Oynatma sırasında ekran kapanmaz (yalnızca oynatırken)
- [ ] Hiçbiri bütçe/kapı davranışını değiştirmez
