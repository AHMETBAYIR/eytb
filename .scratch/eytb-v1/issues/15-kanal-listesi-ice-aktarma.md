# 15: Ebeveyn — kanal listesi içe aktarma

**What to build:** Veli, elindeki kanal listesini tek hamlede içe aktarır; 20 kanalı tek tek eklemek zorunda kalmaz. Onboarding'in en büyük sürtünmesi bu.

**Blocked by:** 05 (kanal allowlist yönetimi)

**Status:** ready-for-agent

- [ ] NewPipe JSON abonelik dosyası içe aktarılır (kanal URL'leri çıkarılır)
- [ ] Düz metin liste (satır başına bir URL/handle) yapıştırılarak da aktarılır
- [ ] İçe aktarma sonrası özet: "12 kanal eklendi, 2 zaten vardı, 1 çözülemedi"
- [ ] Çözülemeyen satırlar listelenir; sessizce yutulmaz
- [ ] Yalnızca **ebeveyn modu**'nda çalışır; çocuk modunda görünmez
- [ ] Her kanal `UC…` kimliği doğrulanarak eklenir (çözülmemiş yol parçası yazılmaz)
