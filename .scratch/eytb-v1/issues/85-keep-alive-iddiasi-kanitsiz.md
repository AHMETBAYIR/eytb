# 85: Keep-alive iddiasının düşürülmesi — "kanıtlanmamış" işareti

**What to build:** `HttpsFetcher`'ın başarı yolunda `disconnect()` çağırmama davranışı **kodda
kalır**; ancak "her video 6 istek × 100–250 ms ek el sıkışma öder" iddiası JVM'de kanıtlanamadığı
için `HttpsFetcher` KDoc'unda ve denetim notlarında **kanıtlanmamış** olarak işaretlenir. Cihaz
ölçümü yapılmayacak.

**Blocked by:** — (belge düzeltmesi; sürüm kapısı değil)

**Status:** done (2026-12-15)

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

- [x] `HttpsFetcher.kt` KDoc tuzak 5'te iddia "kanıtlanmamış" olarak işaretlendi; "her istek TCP +
      TLS el sıkışması öder" ifadesi kalmadı (grep: yalnız "kanıtlanmamıştır" ve JDK 21'in eski/yeni
      kodu ayırt etmediği notu var).
- [x] Denetim notlarında/iddiayı tekrarlayan notlarda (grep: `docs/v1-kapanis.md:173`,
      `HttpsFetcherTest` KDoc) "kanıtlanmamış" ibaresi var; "cihazda ölçülmeli" ifadesi yok.
- [x] `HttpsFetcher.kt` üretim kodu değişmedi (`execute` mantığı aynı; bu kapanışta üretim dosyasına
      dokunulmadı).
- [x] `HttpsFetcherTest` yeşil — `ardisik istekler tek baglantiyi yeniden kullanir`: 8 POST,
      kontrol (yarı okuyup disconnect) = 8 bağlantı, konu (HttpsFetcher) = **1 bağlantı**.
- [x] Cihaz ölçümü yapılmadı (bilinçli karar; ürün sahibi talimatı). Cronet/:net **geri eklenmedi**:
      bağımlılık/APK boyutu getirisi kanıtlanmış bir kazanç yok.
