# 08: Günlük bütçe, program penceresi ve güvenilir saat

**What to build:** Ebeveyn bir **günlük bütçe** ve günün **program penceresi**'ni belirler; çocuk sınıra yaklaştığını görür, sınır dolunca oynatma durur, ve cihaz saatini değiştirmek bunu geri almaz.

**Blocked by:** 02 (PolicyEngine), 04 (ebeveyn modu), 07 (oynatma var)

**Status:** ready-for-agent

- [ ] Ebeveyn dakika cinsinden **günlük bütçe** belirler
- [ ] Ebeveyn haftanın günleri için **program penceresi** belirler
- [ ] Oynatma süresi bütçeden düşer; gerçek oynatma ile defter arasındaki sınır bir kez doğrulanır
- [ ] Bütçe dolduğunda oynatma durur ve azarlamayan, ne zaman devam edeceğini söyleyen bir mesaj çıkar
- [ ] Pencere dışında oynatma engellenir ve ne zaman izlenebileceği söylenir
- [ ] Kalan süre çocuğa görünür
- [ ] Cihaz saati ileri alındığında bütçe geri gelmez; sıçrama kaydedilir
- [ ] Ebeveyn bugün kalan bütçeyi **ebeveyn modu**'nda görür
