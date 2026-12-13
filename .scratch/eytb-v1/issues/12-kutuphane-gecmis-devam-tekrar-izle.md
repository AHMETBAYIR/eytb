# 12: Kütüphane — geçmiş, kaldığı yerden devam, "tekrar izle"

**What to build:** Çocuk bir videoyu yarıda bırakıp geri döndüğünde kaldığı yerden devam eder; feed'de "Tekrar izle" satırı, izlediklerini tekrar bulmasını sağlar. Bu satır **autoplay'in yerine** geçer: kaydırmaya devam edecek bir şey verir, ama allowlist dışına çıkmaz.

**Blocked by:** 23 (profil — veri modeli), 07 (feed + oynatıcı), 03 (kapı)

**Status:** ready-for-agent

- [ ] İzleme geçmişi tutulur ve **yalnızca allowlist içindeki** videolardan oluşur
- [ ] Konum kalıcıdır (süreç ölümünde kaybolmaz) ve oynatma 10 sn'de bir tek transaction'da yazar
- [ ] Feed'in üstünde "Tekrar izle" satırı: en son yarıda kalan 5–10 video
- [ ] Bir video bitirildiğinde "tekrar izle"den düşer, geçmişte kalır
- [ ] Kanal allowlist'ten çıkarılırsa o kanalın geçmiş/tekrar-izle satırları **anında** görünmez olur
- [ ] Otomatik oynatma (sıradaki video) **yoktur**; yerine yalnızca bu satır vardır
