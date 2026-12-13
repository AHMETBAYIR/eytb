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

- [ ] Her oynatıcı düğmesinin dokunma alanı ≥48×48 dp (Layout Inspector ile ölçülür)
- [ ] Görsel boy **değişmedi** — ekran görüntüsü önce/sonra aynı düzen
- [ ] TalkBack odak halkası 48 dp alanı gösteriyor
- [ ] Cihazda: oynatıcı ekran görüntüsü + `dump` ile `pillHeight` değeri
- [ ] %200 yazı ölçeğinde metin kırpılmıyor (aynı turda kontrol)
