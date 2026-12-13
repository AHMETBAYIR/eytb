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
