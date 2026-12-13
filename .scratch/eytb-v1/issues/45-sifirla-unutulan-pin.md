# 45: Unutulan PIN — tüm veriyi sıfırla

**What to build:** Giriş ekranında **"Tüm veriyi sıfırla"**: yazılı onayla (`SIFIRLA`), bütün
profiller/allowlist/geçmiş/listeler/indirmeler silinir, uygulama ilk kuruluma döner.

**Status:** ready-for-agent

## Neden gerekli

`41` (PIN değiştir) unutulan PIN'i **çözmez**: değiştirmek için eski PIN gerekir. Bugün tek yol
Android ayarlarından uygulama verisini silmek — orada yanlış şeyi silmek işten bile değil, ve
arayüz bunu hiç anlatmıyor.

## Kurallar

- Giriş ekranında, PIN alanının altında **ikincil** bir bağlantı: *"PIN'i unuttum"*.
- İki adım: (1) ne silineceğini **tek tek yazan** onay ekranı, (2) `SIFIRLA` yazılı onay.
  Tek dokunuşla silme yok.
- Silinen: profiller (allowlist, bütçe, pencere, tavanlar), izleme geçmişi, yerel listeler,
  kaydedilen kanal listeleri, indirmeler (dosyalar dahil), denetim kaydı, indeks.
- Silinmeyen: uygulama, keystore dışında hiçbir şey.
- Sıfırlama **denetim kaydına** yazılmaz — kayıt da siliniyor; bunun yerine bir sonraki açılışta
  log'a tek satır (`veri sıfırlandı`) düşülür.
- Sıfırlama **çevrimdışı** çalışır (ağ gerekmez).

## Kabul

- [ ] Sıfırlama sonrası ilk kurulum ekranı geliyor, eski PIN **reddediliyor**
- [ ] Dosyalar gerçekten gidiyor (indirmeler dahil) — `dump` boş, disk küçülüyor
- [ ] Yanlış onay yazısı (`sifirla` / `Sıfırla`) reddediliyor
- [ ] Test: saf sıfırlama fonksiyonu + "son profil silinemez" (44) ile çakışmıyor
      (sıfırlama profil *silme* değil, *kurulumu geri alma*)
- [ ] Cihaz kanıtı: sıfırlama öncesi/sonrası ekran görüntüsü + `dump`
