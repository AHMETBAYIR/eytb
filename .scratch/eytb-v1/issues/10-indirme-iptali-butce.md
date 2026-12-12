# 10: İndirme iptali ve bütçe etkileşimi

**What to build:** Kanal **kanal allowlist**'ten çıkarıldığında cihazdaki indirmeleri anında oynanamaz hale gelir, ve indirilmiş içerikten izlemek de **günlük bütçe**'yi tüketir. Böylece "bugün indir, yarın sınırsız izle" bir açık olmaktan çıkar.

**Blocked by:** 08 (bütçe), 09 (indirme)

**Status:** ready-for-agent

- [ ] Kanal allowlist'ten çıkarıldığında o kanalın indirilmiş videoları anında oynanamaz olur
- [ ] İndirilmiş videodan izleme süresi **günlük bütçe**'den düşer
- [ ] Bütçe dolduğunda indirilmiş video da oynatılamaz
- [ ] İndirilmiş içerik **içerik kapısı**'ndan geçer; dosyanın cihazda olması bir yetki sayılmaz
- [ ] İzni geri alınmış indirmeler için temizlik davranışı tanımlı (oynatılamaz ve kullanıcıya görünür)
