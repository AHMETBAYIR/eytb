# 34: Yatay modda ızgara — ana sayfa

**What to build:** Cihaz yatayken `İzle` feed'i **ızgara** olsun (2–3 sütun); dikeyde liste kalsın.
Ürün sahibi: *"in landscape mode use grids at home page"*.

**Blocked by:** 07 (feed), 17 (görünüm ayarları)

**Status:** done

**Tamamlandı (ticket 34, cihazda doğrulandı):** sütun kuralı Flow'dan kopyalandı
(`app/…/ui/flow/ui/components/FeedGridLayout.kt`, `feedGridLayoutFor`): **ölçülen genişlik**
giriyor, hücre sayısı çıkıyor — 600 dp altı tek sütun (mevcut liste), 600–840 dp iki,
840 dp üstü sığdığı kadar (tavan 3; hücre 460 dp'yi geçerse 4). Karar `Configuration
.orientation`'a bakmıyor, `BoxWithConstraints.maxWidth`'e bakıyor. Feed **tek**
`LazyVerticalGrid` oldu: `LazyColumn` kalktı, dikeyde `GridCells.Fixed(1)`, yatayda 2–3 sütun;
şerit ve bölüm başlıkları `GridItemSpan(maxLineSpan)` ile tam genişlik. Bu cihazın yatayı
~886 dp olduğu için **3 sütun** çıkıyor (kabul: en az 2); iki sütunlu bant 600–840 dp ve
`FeedGridLayoutTest`'te kilitli. Ebeveyn tercihi (`FeedLayout`) silinmedi: `LIST` = otomatik,
`GRID` = her genişlikte sabit iki sütun (ticket 17'nin davranışı). Kanıt:
`reports/ticket-34/` (4 ekran görüntüsü + döndürme ölçümleri), `docs/ATTRIBUTION.md`
(Ticket 34 tablosu), `FeedGridLayoutTest` (7 JVM testi).

## Kopyalanacak (ADR-0005)

| Kaynak (Flow) | Satır | İç-dış import |
|---|---|---|
`ui/components/FeedGridLayout.kt` | **165** | 6 — sütun sayısı, `GridCells.Fixed`/`Adaptive`, `feedGridLayoutFor(...)` eşikleri |
`ui/screens/home/HomeFeedGrid.kt` | 180 | 13 — ızgara gövdesi |

`FeedGridLayout`'ın özü: genişliğe göre **otomatik sütun**, kullanıcı tercihi varsa sabit sütun,
dar ekranda tek sütun + kart taşması (`cardsBleed`). Biz yalnız **otomatik** kısmı kullanacağız
(sabit sütun tercihi ticket 17'nin işi).

## Kabul

- [x] Yatayda **en az 2 sütun**, geniş tablette 3; dikeyde tek sütun (mevcut liste)
- [x] Sütun kararı **genişliğe** göre (sabit "orientation" kontrolü değil) — katlanabilir cihaz ve çoklu pencere de doğru çalışsın
- [x] Izgarada kart küçülür ama **normal yoğunluk** korunur (çocuk uygulaması büyütmesi yok)
- [x] Başlık 2 satır, süre rozeti, ilerleme çubuğu ızgarada da görünür
- [x] Döndürme oynatıcıyı kapatmıyor (configChanges) ve **feed'de kaydırma konumu korunuyor**
- [x] Kaydırma performansı: `LazyVerticalGrid` anahtarları video kimliği; karışık liste (şerit + kartlar) tek ızgarada bozulmuyor
- [x] Kopyalanan dosyalar kaynak+lisans başlıklı, `docs/ATTRIBUTION.md` güncel
