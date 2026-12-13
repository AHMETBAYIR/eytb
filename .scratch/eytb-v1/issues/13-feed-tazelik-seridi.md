# 13: Feed — tazelik şeridi ve "yeni videolar"

**What to build:** Feed'in en üstünde "Son güncelleme: 12 dk önce" satırı ve yeni içerik varsa "Yeni videolar" düğmesi. Çocuğun "yeni bir şey var mı" sorusunu cevaplar; **trending'in yerine** geçer.

**Blocked by:** 07 (feed)

**Status:** ready-for-agent

**Kısmen yapıldı:** Kısmen: tazelik şeridi feed'de var ('1 kanal · son güncelleme az önce' + 'Yenile'). Eksik: 'yeni videolar' gruplaması ve yaş etiketi kuralı.

- [ ] Feed'in üstünde son başarılı yenilemenin yaşı yazar ("az önce", "12 dk önce", "2 sa önce")
- [ ] Yenileme sürerken şerit bunu belli eder (spinner, metin değişimi)
- [ ] Yeni öğe varsa "Yeni videolar (3)" düğmesi listenin başına kaydırır
- [ ] İnternet yoksa şerit bunu söyler ve son bilinen yaşı korur
- [ ] Şerit, allowlist dışı hiçbir kaynaktan içerik önermez (trending/öneri yok)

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
