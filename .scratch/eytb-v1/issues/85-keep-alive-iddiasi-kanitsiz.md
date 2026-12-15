# 85: Keep-alive iddiasının düşürülmesi — "kanıtlanmamış" işareti

**What to build:** `HttpsFetcher`'ın başarı yolunda `disconnect()` çağırmama davranışı **kodda
kalır**; ancak "her video 6 istek × 100–250 ms ek el sıkışma öder" iddiası JVM'de kanıtlanamadığı
için `HttpsFetcher` KDoc'unda ve denetim notlarında **kanıtlanmamış** olarak işaretlenir. Cihaz
ölçümü yapılmayacak.

**Blocked by:** — (belge düzeltmesi; sürüm kapısı değil)

**Status:** backlog

## Neden

Keep-alive düzeltmesinin gövdesindeki dürüst not: JDK 21'de eski kod (her istekte `disconnect()`)
da akış EOF'a ulaşınca bağlantıyı havuza geri koyuyor; mutasyon testi fark vermiyor. Yani "video
başına 6 çağrı × 100–250 ms el sıkışma" iddiası JVM'de üretilemiyor. Ürün sahibi kararı:
**cihazda ölçüm yapılmayacak**; iddia kanıtlanmamış sayılacak; kod değişmeyecek.

## Kural

- `HttpsFetcher.kt` KDoc tuzak 5: "her istek TCP + TLS el sıkışması öder" gibi ölçülmüş gibi
  sunulan ifade kaldırılır/kanıtlanmamış olarak işaretlenir. Yeni ifade açıkça şunu söyler: JVM
  (JDK 21) ölçümü eski ve yeni kodu ayırt etmedi; iddia **kanıtlanmamış**; cihaz ölçümü
  yapılmayacak.
- Denetim notları (iddiayı taşıyan notlar; repoda ayrı dosya yoksa commit gövdesindeki dürüst not
  ve `HttpsFetcherTest` KDoc'u dahil, grep ile bulunur) aynı şekilde "kanıtlanmamış" olarak
  işaretlenir; "cihazda ölçülmeli" beklentisi kaldırılır.
- **Kod kalır:** başarıda akış EOF'a kadar okunup `close()` edilir, `disconnect()` çağrılmaz;
  hatalı yolda `errorStream` kapatıldıktan sonra `disconnect()` çağrılır. `HttpsFetcherTest`'in
  keep-alive bekçisi kalır.
- Bu bir belge/KDoc düzeltmesidir; başka davranış değişmez.

## Kabul

- [ ] `HttpsFetcher.kt` KDoc tuzak 5'te iddia "kanıtlanmamış" olarak işaretlendi; "her istek TCP +
      TLS el sıkışması öder" ifadesi kalmadı (grep).
- [ ] Denetim notlarında/iddiayı tekrarlayan notlarda (grep) "kanıtlanmamış" ibaresi var;
      "cihazda ölçülmeli" ifadesi yok.
- [ ] `HttpsFetcher.kt` üretim kodu değişmedi (`git diff` yalnız yorum/KDoc satırları; `execute`
      mantığı aynı).
- [ ] `HttpsFetcherTest` yeşil (`:app:testDebugUnitTest --tests dev.eytb.HttpsFetcherTest`).
- [ ] Cihaz ölçümü yapılmadı (bilinçli karar; ticket kapanışında bu yazılır).
