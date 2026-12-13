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

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.
