# 32: "Arka planda oynat" düğmesi (ileride)

**What to build:** Bugün uygulamadan çıkılınca ses **durur** (ürün kararı, `AGENTS.md`). Bu ticket
o kararı **isteğe bağlı** yapar: oynatıcıda bir düğme, açıksa uygulama arka plana düşünce oynatma
sürer ve bildirim kalır.

**Blocked by:** 07 (oynatıcı)

**Status:** backlog

- [ ] `AppContainer.backgroundPlaybackAllowed` **kalıcı** olur (bugün yalnız bellekte, `false`)
- [ ] Oynatıcıda düğme: "Arka planda çalmaya devam et" — durumu görünür, varsayılan **kapalı**
- [ ] Açıkken `EytbApplication` arka plan kenarında `stopPlaybackIfBackgroundDisallowed()` erken döner
- [ ] Kapanınca (kullanıcı düğmeyi kapatır **veya** uygulama öldürülür) oynatma durur; süreç ölümünde
      diriliş yok (servis `START_NOT_STICKY`)
- [ ] Bütçe muhasebesi: arka plan sesi **yine sayılır** (bugünkü kural), ve kullanıcı bunu görür
      ("arka planda 12 dk çaldı" satırı ebeveyn özetinde)
- [ ] Bildirim: çalmaya devam ederken `NO_CLEAR` değil, kaydırılıp kapatılabilir olmalı; kapatmak
      oynatmayı durdurur
- [ ] Test: bayrak açık/kapalı iki senaryo, `PlaybackService.onStartCommand` erken dönüşü
