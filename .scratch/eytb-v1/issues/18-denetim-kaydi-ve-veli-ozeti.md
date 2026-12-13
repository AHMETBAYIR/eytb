# 18: Denetim kaydı ve veli özeti

**What to build:** Veli, bugünün kullanımını kanal bazında görür ve reddedilen denemeleri okuyabilir; çocukla konuşacak somut bir zemin olur.

**Blocked by:** 23 (profil — veri modeli), 08 (bütçe/oturum), 05 (allowlist)

**Status:** ready-for-agent

**Kısmen yapıldı:** Kısmen: ebeveyn ekranında 'bugün' özeti var (toplam + kanal başına). Eksik: reddedilen denemelerin denetim kaydı (zaman, gerekçe, video).

- [ ] "Bugün" bölümü: toplam süre + kanal başına dağılım (çoktan aza)
- [ ] Kanalsız geçen süre ayrı satırda ("gezinme")
- [ ] Son N reddedilen deneme: zaman, gerekçe, video/kanal (varsa)
- [ ] Kayıt yalnızca cihazda; hiçbir yere gönderilmez, analytics yok
- [ ] Kayıt, PIN arkasında; çocuk modunda erişilemez
- [ ] Silme: veli tek düğmeyle geçmişi temizleyebilir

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
