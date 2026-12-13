# Öneri, izinli havuzun içinde çalışır

Ürün "öneri" özelliğini kabul etti: mevcut kanallardan, kullanıcının **daha önce ve son
izlediğine** göre yeni video çıkarma. Bu ADR, önerinin **nereden** beslendiğini sabitler.

## Karar

- Öneri **yalnız izinli kanallar** havuzundan seçer. Kaynak: yerel indeks (allowlist ile dolu) +
  profilin izleme geçmişi. **Ağa çıkmaz.**
- **"Keşif" yüzeyi yoktur**: allowlist dışından içerik getiren, "bunları da beğenebilirsin" diyen
  bir yol açılmaz. Açılırsa ADR-0001 (fail-closed kapı) delinir.
- Kanal allowlist'ten çıkınca o kanalın önerileri **anında** düşer.

## Neden kelime önemli

Önceki sözlük "öneriler"i yasaklıyordu çünkü **otomatik sıradaki video** anlamında kullanılıyordu
(autoplay). Yeni özellik o değil: kullanıcı **seçiyor**, biz yalnız sıralıyoruz. Bu yüzden
"öneri" yeniden tanımlandı (GLOSSARY) ve autoplay yasağı **olduğu gibi** duruyor.

## Considered Options

- **Yalnız sıralama** ("öneri" kelimesini hiç kullanmama): daha güvenli kelime seçimi, ama ürün
  sahibi özelliği "öneri" olarak adlandırdı; sözlüğü ürüne uydurmak yerine ürünü sözlüğe
  uydurmak, bir gün "öneri" diyen geliştiricinin yanlış şeyi inşa etmesine yol açar.

## Consequences

- Öneri motoru `:data-index`/`:policy` içinde **saf** ve test edilebilir; "ağ yok" iddiası testle
  doğrulanır (derlenmiş sınıflarda `java/net`, `okhttp`, `ContentSource` aranır).
- Feed sıralaması (ticket 35) ve öneri aynı havuzdan beslenir; ikisi de **izinli** içerikle sınırlı.
