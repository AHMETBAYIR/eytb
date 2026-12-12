# 02: PolicyEngine — saf izin/ret hesabı

**What to build:** Bir video, bir **kanal allowlist**, bir **program penceresi**, bir **günlük bütçe** ve bir **güvenilir saat** verildiğinde "izlenebilir mi, değilse neden" sorusunu cevaplayan saf hesap. Kullanıcı bunu doğrudan görmez; ürünün en kritik değişmezi burada yaşıyor ve testlerle görünür.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Kanalı allowlist'te olmayan video reddedilir, gerekçe döner
- [ ] Program penceresi dışındaki an reddedilir; pencere sınırları (açılış/kapanış anı) doğru
- [ ] **Günlük bütçe** tükendiğinde reddedilir; kalan süre de döner
- [ ] Bütçe gece yarısına değil **program penceresi**'nin açılışına çıpalı sayılır
- [ ] **Güvenilir saat** ileri/geri sıçradığında bütçe geri verilmez, sıçrama kaydedilir
- [ ] Karar verilemeyen her girdi (bilinmeyen kanal kimliği, okunamayan kayıt) **reddeder**
- [ ] Hiçbir Android tipi kullanılmaz; JVM testinde emülatörsüz çalışır
- [ ] Test adları domain sözlüğünü kullanır (allowlist, program penceresi, günlük bütçe)
