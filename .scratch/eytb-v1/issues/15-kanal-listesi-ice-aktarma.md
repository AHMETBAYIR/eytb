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
