# 24: Kanal sınırı — toplamdan bağımsız süre tavanı

**What to build:** Ebeveyn bir kanala **günlük süre tavanı** koyabilir ("bu kanaldan günde 30 dk").
Toplam bütçe ayrı işlemeye devam eder; **ikisinden önce dolan durdurur**. Kanal sınırı profilin
parçasıdır (ADR-0006).

**Blocked by:** 23 (profil), 08 (bütçe + kanal bazında muhasebe)

**Status:** ready-for-agent

- [ ] Profil modeline `caps: Map<ChannelId, Minutes>`; varsayılan boş (tavan yok)
- [ ] `PolicyEngine` yeni bir `DenyReason` üretir (`CHANNEL_BUDGET`) ve **toplam bütçeden önce** kontrol eder
- [ ] Reddin metni çocuk dilinde ve **hangi sınıra takıldığını** söyler: "Bu kanal için günlük süren doldu."
- [ ] Ebeveyn ekranında kanal satırında tavan alanı (boş = tavan yok)
- [ ] Tavan kaldırılınca o kanal aynı gün içinde **yeniden açılır** (yeniden başlatma gerekmez)
- [ ] Testler: tavan altı geçer, tavan aşılınca reddeder, toplam dolunca tavan boş olsa da reddeder, iki sınır aynı anda test edilir, tavan 0 → o kanal tamamen kapalı
- [ ] Kanal allowlist'ten çıkarılınca tavanı da düşer (yetim tavan kalmasın)
