# 39: Oynatıcı dokunma hedefleri 48 dp

**What to build:** Oynatıcı düğmelerinin **görsel** boyu 32 dp kalsın, **dokunma alanı** 48 dp olsun.

**Status:** ready-for-agent

## Ölçülen sorun

`EytbPlayerScreen.kt:979` → `pillHeight = 32.dp`, `pillsRowMinHeight = 40.dp`.
`PlayerIconButton.kt` bunu **bilerek** seçmiş: *"IconButton reserves a 48dp minimum interactive
size, which would grow a 28dp pill's slot and move everything beside it."*

Yani Flow'un estetik kararı, 48 dp kuralını devre dışı bırakmış. Hedef kitle 4–15: küçük uçtaki
çocuk için 32 dp hedef yarı yarıya.

## Çözüm (görsel değişmesin)

- `PlayerPillIconButton`: dış `Modifier.size(48.dp)` (dokunma alanı), içinde `size(buttonSize)`
  yüzey. Yerleşim `pillHeight` ile aynı kalır — komşu öğeler kaymaz.
- `pillsRowMinHeight` 40 → **48**; zaten yer olan satırda büyüme yok, yalnız hedef büyür.
- Sürükleme ile seek jesti (varsa) 48 dp alanla çakışmasın: jest alanı ayrı `pointerInput`.

## Kabul

- [x] Her oynatıcı düğmesinin dokunma alanı ≥48×48 dp (Layout Inspector ile ölçülür)
- [x] Görsel boy **değişmedi** — ekran görüntüsü önce/sonra aynı düzen
- [x] TalkBack odak halkası 48 dp alanı gösteriyor
- [x] Cihazda: oynatıcı ekran görüntüsü + `dump` ile `pillHeight` değeri
- [x] %200 yazı ölçeğinde metin kırpılmıyor (aynı turda kontrol)

## Uygulama (yapıldı)

Görsel yüzey 32 dp, **dokunma kutusu 48 dp**, yerleşim kutusu 32 dp:

```
Box(Modifier.size(buttonSize))                  // slot: 32 dp — komşular bunu görür
  Box(requiredHeightIn(48.dp)                   // hedef: 48 dp, slotu taşar
      .requiredWidthIn(min = 48.dp)
      .clickable(...))                          // semantik + TalkBack dikdörtgeni burada
    Surface(Modifier.size(buttonSize))          // çizilen yüzey: 32 dp
```

`required*` şart: `sizeIn`/`widthIn` gelen 32 dp kısıtına geri kırpılıyor ve hedef 32 dp
kalıyordu (ilk derlemede tam olarak bu oldu: 32×48 dp ölçüldü). `pillsRowMinHeight` 40 → 48
(`PlayerTouchTargetSize`); satır `zIndex(3f)` ile şeridin üstünde, yoksa 48 dp'lik şerit
jestinin üst 9 dp'si düğmenin alt bandını yiyor.

## Cihaz kanıtı (1080×2376, 411 dpi → 1 dp = 2.57 px; 48 dp = 123 px)

`uiautomator dump` (erişilebilirlik düğüm ölçüsü = TalkBack odak dikdörtgeni):

| Düğme | Ölçülen | dp |
|---|---|---|
| Tam ekran | `[947,2151][1070,2274]` = 123×123 px | 47.9×47.9 |
| Küçült / Listeye ekle / Altyazı / Ayarlar | 123×123 px | 47.9×47.9 |
| Süre hapı | `[31,2150][392,2273]` (y 123 px) | 48 yüksek |
| Kalite hapı ("SD") | `[795,2151][946,2274]` = 123×123 px | 47.9×47.9 |

Taşan bant gerçekten tıklanabilir: `(953, 2264)` — görsel dairenin 5 dp solunda, 10 dp
altında, yani hem yatay hem dikey bantta — tam ekranı açtı (ekran görüntüsünde letterbox
kayboldu, `RESIZE_MODE_ZOOM`), oysa konum sıçramadı (şerit jesti yutmadı).

%200 yazı ölçeği (`font_scale=2.0`, sonra 1.0'a geri alındı): kırpılma **yok**. Süre hapı
metni 2185..2226 px (görsel yüzey 2171..2253), kalite hapı 2191..2232 — hiçbir mürekkep
kırpma kenarına değmiyor. Not: `labelLarge` satır kutusu %200'de 40 dp, hap 32 dp; satır
kutusunun 8 dp'si taşıyor ama **glif taşmıyor**.
