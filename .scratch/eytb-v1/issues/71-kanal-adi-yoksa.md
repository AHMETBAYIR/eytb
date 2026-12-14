# 71: Kanal adı yoksa **ham kimlik** gösteriliyor

**Status:** ready-for-agent · küçük, cihazda görüldü (tablet çift panel, 2026-12-14)

## Görülen

```
Kanal listesi (≥900 dp, çift panel):
  [U] UC4QobU6STFB0P…   son video 21 yıl önce
  [U] UCQZc4xaRHJvDw…
  [U] UCsXVk37bltHxD1…
```

Kanal adı bilinmediğinde ad **ham `UC…` kimliğine** düşüyor; avatar harfi de "U" oluyor.
Bu, çocuğa gösterilen bir ekranda anlamsız (ve kimlik bir iç bilgi).

## Kural

- Ad yoksa: başlık **"Kanal"** (ya da ilk videonun başlığından türetme YOK — uydurma olur),
  avatar harfi **"K"**, ve alt satırda `son video …` kalır.
- Ham `UC…` kimliği **hiçbir kullanıcı yüzeyinde** görünmez (liste, kanal sayfası, arama,
  indirme satırı, öneri). Kimlik yalnız köprü/log içindir.
- Ad sonradan gelirse (tarama `track()` ile kanal adını yazar — ticket 47) liste **tazelenir**.
- Ekran okuyucu için: `"Kanal, son video 2 hafta önce"` (kimlik okunmaz).

## Kabul

- [ ] Adı olmayan kanalda liste "Kanal" + "K" gösteriyor, `UC` ile başlayan metin **yok**
- [ ] Test: `ad yoksa ham kimlik gosterilmez` (5 yüzey aynı üreticiden)
- [ ] Test: `ad gelince liste tazelenir`
- [ ] Cihaz: adı boş bir kanal eklenip (`op allow` yalnız kimlikle) liste görüntülenir
