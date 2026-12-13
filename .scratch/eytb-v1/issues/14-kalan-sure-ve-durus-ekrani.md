# 14: Kalan süre rozeti ve duruş/kilit ekranı

**What to build:** Çocuk kalan süresini görür; süre bitince uygulama kilitlenir ve **azarlamayan** tek cümlelik bir ekran çıkar. Video durur, ama uygulama "ceza" gibi davranmaz.

**Blocked by:** 08 (bütçe + oturum muhasebesi)

**Status:** ready-for-agent

**Kısmen yapıldı:** Kısmen: kalan bütçe rozeti feed'de ve oynatıcıda var ('78 dk'); bütçe dolunca oynatma duruyor (cihazda kanıtlı). Eksik: duruş/kilit ekranının görsel doğrulaması — ekran görüntüsü hiç alınamadı.

- [ ] Feed başlığında ve oynatıcıda kalan süre rozeti ("21 dk kaldı"), saniye saniye yanıp sönmez
- [ ] Süre dolunca oynatma durur ve kilit ekranı çıkar; geri tuşu kilidi açmaz
- [ ] Kilit ekranı tek cümle + tek düğme; `DenyReason` → Türkçe metin eşlemesi
- [ ] PIN ile veli girebilir, süre ekleyebilir; kilit kalkar
- [ ] Program penceresi dışında da aynı kilit (farklı cümle)
- [ ] Kırmızı/uyarı ikonu/ses yok; ton bilgilendirici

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
