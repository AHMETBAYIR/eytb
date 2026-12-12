# 03: İçerik kapısı — decorator, filtre değil

**What to build:** İçeriğe giden tek yol bir kapıdan geçiyor. Kanalı allowlist'te olmayan bir video için oynatılabilir adres hiç üretilmiyor, ve bunun böyle olduğu sahte bir içerik kaynağıyla kanıtlanıyor.

**Blocked by:** 01 (extractor zemini), 02 (PolicyEngine)

**Status:** ready-for-agent

- [ ] İçerik okuması tek bir arayüzden geçiyor; uygulamanın geri kalanı extractor'a doğrudan erişemiyor
- [ ] Politika, gerçek içerik kaynağının **üstünde** bir decorator olarak duruyor (ADR-0001)
- [ ] Sahte kaynakla test: allowlist dışı video için kaynağa **hiç** çağrı yapılmıyor
- [ ] Sahte kaynak hata fırlattığında sonuç **ret**, izin değil
- [ ] Kapının etrafından dolaşan ikinci bir stream çözümleme yolu yok (testle veya derleme düzeyinde kanıtlı)
- [ ] Ret durumu, hangi gerekçeyle reddedildiğini taşıyor
