# 05: Kanal allowlist yönetimi

**What to build:** Ebeveyn, **ebeveyn modu**'nda kanal ekler ve çıkarır. Eklenen kanalın adı ve avatarı görünür, indekslenme durumu görünür. Kanal çıkarıldığında etkisi anındadır.

**Blocked by:** 03 (kapı), 04 (ebeveyn modu)

**Status:** ready-for-agent

- [ ] Kanal, URL veya handle yapıştırılarak eklenir
- [ ] Kanal adıyla aranarak da eklenir; bu arama yalnızca **ebeveyn modu**'nda çalışır (çocuk modu aramasından ayrı bir yüzey)
- [ ] Eklenen kanal adı ve avatarıyla allowlist'te listelenir
- [ ] Yeni eklenen kanal "indeksleniyor" durumundan "hazır" durumuna geçer; bu durum arayüzde görünür
- [ ] Kanal allowlist'ten çıkarılabilir, etkisi anındadır
- [ ] **Kanal allowlist** boşken uygulamada hiçbir video izlenemez ve bu durum anlaşılır biçimde anlatılır
- [ ] Aynı kanal iki kez eklenemez
