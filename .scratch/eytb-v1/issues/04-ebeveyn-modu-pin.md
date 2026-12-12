# 04: Ebeveyn modu ve PIN

**What to build:** İlk açılışta ebeveyn PIN belirler. Sonrasında uygulama **çocuk modu**'nda açılır, ve **ebeveyn modu**'na yalnızca PIN ile girilir. Çocuk uygulamayı eline aldığında ayarlara ulaşamaz.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] İlk açılış PIN belirlemeyi zorunlu kılar; atlanamaz
- [ ] PIN, bcrypt (cost ≥ 12) özeti olarak Keystore destekli şifreli saklamada tutulur; düz metin veya tuzsuz özet yok
- [ ] Uygulama varsayılan olarak **çocuk modu**'nda açılır
- [ ] **Ebeveyn modu**'na geçiş PIN ister
- [ ] Yanlış PIN denemeleri sınırlı ve artan bekleme süreli
- [ ] Uygulama bir süre arka planda kaldıktan sonra PIN yeniden sorulur
- [ ] PIN değiştirilebilir; kurtarma yolu yok
