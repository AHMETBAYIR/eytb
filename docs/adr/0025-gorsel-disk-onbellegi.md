# Görsel (thumbnail/avatar) disk LRU önbelleği + küçültülmüş decode

## Bağlam

`RemoteImage` yalnız süreç içi 48 bitmap'lik LRU tutuyordu; feed'de kaydırıp geri dönünce ya
da süreç yeniden başlayınca thumbnail'ler yeniden ağdan iniyordu. 48 * 1280x720 ARGB ≈ 170 MB'a
kadar çıkabildiğinden bellek LRU'su da **adet** yerine **bayt** sınırına geçmeliydi.

## Karar

- `ImageDiskCache` (saf `java.io` + sha256 isim, JVM testli): `context.cacheDir/remote-image-cache`,
  dosya adı `sha256(url).img` (URL diskte görünmez), atomik yazım (`.tmp`→rename), okuma dosyaya
  dokunur (`lastModified`), toplam **16 MB** aşılırsa en eski dosyalar silinir.
- `RemoteImage`: önce bellek LRU → sonra disk → sonra ağ (`readBytes()` → diske yaz → decode).
  Diskten gelen baytlar da aynı yolla decode edilir. Hata davranışı aynı (sessiz + `onError`).
- Decode: `inJustDecodeBounds` + `inSampleSize` (2'nin kuvveti) — en büyük kenar ≤ **720 px**
  (`1280x720` → 2× örnekleme, `1920x1080` → 4×). Bellek LRU'su 24 MB bayt sınırlı
  (`allocationByteCount`).
- Ölçüm izi: `Log.d("EytbThumb", "kaynak=disk|ag")` — URL günlükte yok.

## Ölçüm (cihaz, OnePlus Android 16, debug)

- 1. açılış (disk boş): `kaynak=ag` ×4.
- `am force-stop` → 2. açılış: `kaynak=disk` ×4 (`kaynak=ag` 0) — thumbnail'ler ağa çıkmadan
  diskten geldi.
- Birim: `ImageDiskCacheTest` 5 (yaz/oku, sha256 isim, LRU tahliye, yeniden yazım, `sampleSizeFor`).
  `:app:testDebugUnitTest` ilgili test 5/0.
