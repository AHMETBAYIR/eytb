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
