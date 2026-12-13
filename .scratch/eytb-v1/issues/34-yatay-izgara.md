# 34: Yatay modda ızgara — ana sayfa

**What to build:** Cihaz yatayken `İzle` feed'i **ızgara** olsun (2–3 sütun); dikeyde liste kalsın.
Ürün sahibi: *"in landscape mode use grids at home page"*.

**Blocked by:** 07 (feed), 17 (görünüm ayarları)

**Status:** ready-for-agent

## Kopyalanacak (ADR-0005)

| Kaynak (Flow) | Satır | İç-dış import |
|---|---|---|
`ui/components/FeedGridLayout.kt` | **165** | 6 — sütun sayısı, `GridCells.Fixed`/`Adaptive`, `feedGridLayoutFor(...)` eşikleri |
`ui/screens/home/HomeFeedGrid.kt` | 180 | 13 — ızgara gövdesi |

`FeedGridLayout`'ın özü: genişliğe göre **otomatik sütun**, kullanıcı tercihi varsa sabit sütun,
dar ekranda tek sütun + kart taşması (`cardsBleed`). Biz yalnız **otomatik** kısmı kullanacağız
(sabit sütun tercihi ticket 17'nin işi).

## Kabul

- [ ] Yatayda **en az 2 sütun**, geniş tablette 3; dikeyde tek sütun (mevcut liste)
- [ ] Sütun kararı **genişliğe** göre (sabit "orientation" kontrolü değil) — katlanabilir cihaz ve çoklu pencere de doğru çalışsın
- [ ] Izgarada kart küçülür ama **normal yoğunluk** korunur (çocuk uygulaması büyütmesi yok)
- [ ] Başlık 2 satır, süre rozeti, ilerleme çubuğu ızgarada da görünür
- [ ] Döndürme oynatıcıyı kapatmıyor (configChanges) ve **feed'de kaydırma konumu korunuyor**
- [ ] Kaydırma performansı: `LazyVerticalGrid` anahtarları video kimliği; karışık liste (şerit + kartlar) tek ızgarada bozulmuyor
- [ ] Kopyalanan dosyalar kaynak+lisans başlıklı, `docs/ATTRIBUTION.md` güncel
