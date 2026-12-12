# 06: Yerel arama indeksi

**What to build:** Çocuk, izin verilen kanalların **içinde** arama yapar. Sonuçlar YouTube'dan değil, cihazdaki yerel indeksten gelir.

**Blocked by:** 03 (kapı), 05 (allowlist'te kanal var)

**Status:** ready-for-agent

- [ ] Allowlist kanallarının uploads geçmişi geriye dönük doldurulup yerel olarak indekslenir
- [ ] Arama yalnızca bu indeksi sorgular; YouTube'un `search` endpoint'ine içerik araması için çağrı yapılmaz (ADR-0003)
- [ ] Sonuçların tamamı allowlist'teki kanallardan gelir
- [ ] Yeni eklenen kanal indekslenmeye alınır; bitince sonuçlarda görünür
- [ ] Kanal allowlist'ten çıkarıldığında videoları indeksten düşer
- [ ] İndeks henüz boşken arama "sonuç yok" ile karışmayan doğru bir durum gösterir
- [ ] İndeks şeması ve güncelleme stratejisi testlerle doğrulanır (bellek içi veritabanı)
