# 58: Tablet — çift panel + okuma ölçüsü

**Status:** ready-for-agent · **Blocked by:** 54

## Ne

- **Kanallar ≥900 dp**: solda kanal listesi (240 dp), sağda kanalın ızgarası; detay ≥2 sütun.
  `<900` dp bugünkü tek panel. Geri tuşu detaydan listeye döner ve **listenin kaydırma konumu korunur**.
- **Listeler ≥840 dp**: liste + `PlaylistDetailRoute` yan yana; satır silme iki panelde de çalışır;
  `ScreenSaver` ile rota geri yüklenir.
- **Okuma ölçüsü >840 dp**: Ebeveyn/Geçmiş/Listeler içeriği **≤720 dp** ortalanır (form alanları dahil).
- **Geçmiş/İzle/Ebeveyn tek panel** kalır (gerekçe: `adaptive-tv.md` §2.3).

## Kabul

- [ ] `wm size` 1200/1600 px @320 ile: Kanallar çift panel, geri+konum korunuyor
- [ ] Listeler çift panel, silme iki panelde de
- [ ] 1280 dp'de Ebeveyn kartı ≤720 dp, Geçmiş satırı ≤720 dp
- [ ] `<840` dp'de hiçbir ekran değişmemiş (telefon regresyonu)
