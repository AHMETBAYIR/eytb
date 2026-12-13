# Ticket 34 — yatayda ızgara: cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug). Tarih: 2026-12-13.
Ekran: 1080×2376, yoğunluk 411 dpi → **dikey 420 dp**, **yatay ~886 dp** (ölçülen içerik
alanı; kesik/nav çubuğu çıktıktan sonra).

## Sütun kuralı — sayısal

Kural tek yerde: `app/…/ui/flow/ui/components/FeedGridLayout.kt` (`feedGridLayoutFor`, Flow'un
`FeedGridLayout.kt`'inden). JVM testi `FeedGridLayoutTest` (7 vaka):

| Genişlik | Sütun | Kart (hücre) | Yoğun kart |
|---|---|---|---|
411 dp (dikey telefon) | **1** | 411 dp | — (satır aralığı 0, bugünkü liste) |
700 dp (katlanabilir açık / çoklu pencere) | **2** | 346 dp | hayır |
886 dp (bu cihazın yatayı) | **3** | 287 dp | hayır |
1400 dp | 3 | — | hayır |
1700 dp | 4 | — | hayır (hücre 460 dp'yi geçince tavan aşılır) |
411 dp + `GRID` tercihi | **2** (sabit) | 205.5 dp | **evet** (ticket 17 görünümü) |

## Ekran görüntüleri

| Dosya | Ne |
|---|---|
| `01-portrait-top.png` | Dikey, feed başında — "Varsayılan" profilinde tek video (jawed) |
| `02-portrait-scrolled.png` | Dikey, **kaydırılmış** liste ("Varsayılan" profilinde kaydırılacak içerik yok; Deniz profili kullanıldı) |
| `03-landscape-grid.png` | **Yatay: 3 sütun** — iki satırlık başlık, süre rozeti, `Kurzgesagt · 4 ay önce` künyesi |
| `04-portrait-back.png` | Yataydan dikeye dönüş: **aynı video tepede** |

## Döndürme ve kaydırma konumu

Üstteki kart, `uiautomator dump` ile (kaydırma sonrası → döndürme → geri döndürme):

```
dikey (kaydırılmış)  : Why Humanity Will Never Leave The Solar System  · How Are Memories Stored… · Why Earth Sucks…
yatay  (user_rotation 1) : aynı üç video, 3 sütun — bounds [62,339][772,620] / [834,339][1543,620] / [1605,339][2314,620]
dikey  (user_rotation 0) : yine aynı ilk video
```

Döndürmede `configChanges` aktiviteyi yeniden kurmuyor; feed **tek** `LazyGridState` kullanıyor
(`LazyColumn` kaldırıldı), öğe anahtarları video kimliği → sütun sayısı 1↔3 değişse de aynı
öğe tepede kalıyor.

## Feed verisi hakkında not

`Varsayılan` profilinin allowlist'inde **tek kanal** var (`jawed`, tek yükleme): feed tek
kart, kaydırma yok. Kaydırma kanıtı için ikinci profil (`Deniz`, 3 kanal, 26 video) debug
köprüsüyle açıldı ve bütçesi geçici olarak 120 dk yapıldı. Sonra **geri alındı**: profil
`default`, Deniz bütçesi 60 dk (kalan 0), allowlist değişmedi, döndürme ayarları `0/0`,
süreç `am force-stop` ile kapatıldı. `am start` **1** kez, ekran görüntüsü **4** kez.
