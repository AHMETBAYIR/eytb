# 54: 600 dp'de ray açılıp ızgarayı **tek sütuna** düşürüyor

**Status:** ready-for-agent · **KRİTİK değil ama ölçülmüş hata** (ticket 38'in soktuğu)

## Ölçülen (adaptive-tv.md §2.2)

```
gezinme kararı : PENCERE genişliği  (EytbPaneScaffold.kt:41 → 600 dp)
ızgara kararı  : İÇERİK genişliği   (FeedGridLayout.kt:135, EytbRoot.kt:926)
```

600 dp'lik pencerede ray açılıyor (80 dp), içerik 520 dp'ye düşüyor → ızgara **1 sütun + 0 marj**.
Yani **ray'ın kazandırdığı ilk sütun 680 dp'de** geliyor, 3 sütun tavanı ~932 dp.

## Kural

- İki eşik **tek kaynaktan** (`WidthClassMediumLowerBound`) ama aynı **uzayda** okunmalı:
  ya ızgaraya **pencere** genişliği verilir, ya raya **içerik** eşiği (600+80) uygulanır.
  Hangisi seçilirse seçilsin, 600 dp'de sonuç **2 sütun + 16 dp marj** olmalı.
- Karar tek bir yerde yazılı (yorum değil, test).

## Kabul

- [ ] JVM testi: `feedGridLayoutFor(600.dp)` → **2 sütun**; `(590.dp)` → 1 sütun; `(932.dp)` → 3
- [ ] Cihazda `wm size 1180x2376` (≈600 dp) → ray **açık**, ızgara **2 sütun**, marj 16 dp
- [ ] `wm size reset` sonrası telefon düzeni **değişmemiş**
