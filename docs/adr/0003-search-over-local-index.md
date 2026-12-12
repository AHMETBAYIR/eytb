# Arama yerel indekste yapılır, YouTube aramasında değil

Allowlist içi arama, YouTube'un `search` endpoint'ine sorgu atıp sonuçları kanala göre elemek yerine, **kanal allowlist**'teki kanalların uploads akışlarından yerel olarak indekslenmiş videolar üzerinde yapılır. Sebep: uzak aramanın sonucunu filtrelemek **içerik kapısı**'nı garanti etmez (sayfalama boyunca kaçak sonuç riski), `search` endpoint'i InnerTube'un en kırılgan ve en sık değişen yüzeylerinden biridir, ve yerel indeks ürünün ihtiyaç duyduğu extraction yüzeyini küçültür — ADR-0002'nin güncelleme temposu hedefine doğrudan hizmet eder.

## Considered Options

- **YouTube araması + sonuçları allowlist'e göre ele.** Daha geniş sonuç kümesi, ama allowlist dışı içerik ağdan gelir ve filtresi tek noktada tutulamaz; sayfalama boyunca kaçak riski ve kırılgan `search` endpoint'ine bağımlılık doğar.
- **Hiç arama olmasın.** En basit fail-closed, ama çocuk izinli kanallar içinde bir şey bulamaz hale gelir. Kabul edilmedi.

## Consequences

- Allowlist kanallarının uploads geçmişi bir miktar **backfill** edilmeli; indeks derinliği bir ürün parametresi olarak ayarlanmalı.
- Yeni kanal eklendiğinde indekslenmesi gerekir — bu bir arka plan işi, ve ebeveyn modunda "kanal henüz hazır değil" durumu görünür olmalı.
- `search` endpoint'i **içerik** araması için extraction yüzeyinden çıkar; buna karşılık yerel indeks bir şema, bir güncelleme stratejisi ve disk bütçesi getirir.
- **Kapsam sınırı**: bu karar yalnızca çocuk modundaki içerik aramasını kapsar. **Ebeveyn modu**'nda kanal bulmak için YouTube'un kanal araması kullanılır — nadir, ebeveyn tarafından başlatılan bir işlem. Bu yol kırılırsa ebeveyn kanalı URL ile ekleyebilir, yani çocuk modu bundan etkilenmez; kanal araması bu yüzden bir kolaylık, bir bağımlılık değil.
