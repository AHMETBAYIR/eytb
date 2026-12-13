# Playlist bir izin birimi **değildir**

Kanal sayfasındaki listeler erişilebilir, çocuk kitaplığına dışarıdan liste ekleyebilir. Ama bir
listenin içindeki videoların "kaynağı önemli değil" **denemez**: her video, oynatma anında
**kanal allowlist**'ine göre süzülür.

## Karar

- **İzin birimi yalnız kanaldır.** Playlist bir izin birimi değil, bir **düzen**dir (koleksiyon).
- Kanal listesi açıldığında içindeki videolardan allowlist dışı kanallara ait olanlar **görünmez**.
- Çocuk, kitaplığına dışarıdan bir kanal listesi **ekleyebilir** (Q2 = b). Eklemek izin vermez:
  liste bir görünümdür, süzme yine kanal bazında yapılır.
- Kanal allowlist'ten çıkarsa: o kanalın listeleri de, listelerin içindeki o kanalın videoları da
  anında düşer.

## Neden

Ürün sahibi "şimdilik hayır" dedi (Q1): playlist izin birimi olsaydı, allowlist'te olmayan bir
kanalın videoları bir listenin içinden izlenebilirdi — yani içerik kapısı (ADR-0001) tek bir
yoldan delinirdi. "İçindeki videoların kaynağı önemli değil" cümlesi **çekici** ama ürünün tek
değişmezini kaldırır: sınır, kanal sınırıdır.

## Considered Options

- **Playlist = izin birimi** (kanal | playlist): esnek, "müfredat listesi" senaryosunu çözerdi.
  Reddedildi — çocuk liste ekleyebildiği için (Q2=b) çocuk kendi iznini üretmiş olurdu.
- **Playlist = düzen** (seçilen): allowlist tek otorite kalır; listeler yalnız gruplar.

## Consequences

- Ticket 36 (kanal sayfası) listeleri gösterirken **kanal bazında süzer**; dış kanalların videoları
  listede görünmez (sessizce gizlenir, "kullanılamıyor" satırı gösterilmez).
- Ticket 21 (kendi listelerim) dış liste ekleme yolunu kazanır; eklerken liste bir **görünüm**
  olarak saklanır, içindeki videolar yine kapıdan geçer.
- İleride "müfredat listesi" gerekirse bu ADR'nin **açıkça** değiştirilmesi gerekir — sessizce
  genişletilemez.
