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

## Uygulama

- **Tek liste** `ResetStore` (8 depo) + `ResetRunner`; silme `AppContainer.wipeStore` içinde
  `when` ile **exhaustive** — dokuzuncu depo plana yazılmazsa derleme kırılır.
- Tamlık nöbetçisi `ResetPlanTest`: `AppContainer.kt` kaynağındaki depo alanları planla
  karşılaştırılır; eksik depo testi kırmızı yapar.
- Onay kararı saf: `ResetPlan.decide(typed)` → `Confirmed` / `Refused`. Hem ekran hem
  debug köprüsü (`op reset --es confirm SIFIRLA`) aynı kararı okuyor.
- Sıfırlama sonrası süreç biter: defter/çıpa/önbellek bellekte kopya tutuyor, yaşasaydı
  silinmiş veriyi geri yazabilirdi. Bir sonraki açılış `veri sıfırlandı` loglar (denetim
  kaydı da silindiği için tek iz `filesDir` işareti).
- `FailClosedScreen` de aynı yolu açıyor (bozuk PIN kaydı için tek çıkış artık uygulama içi).

## Testler (`:app:testDebugUnitTest`)

`sifirlama sekiz depoyu de temizler` · `yanlis onay yazisi reddedilir` ·
`sifirlama sonrasi eski pin reddedilir` · `sifirlama profilsiz duruma doner` ·
`sifirlama plani appcontainer daki butun depolari kapsar` — 5/5 yeşil.

## Cihaz (2026-12-14, `localhost:5555`)

```
$ … --es op reset --es confirm sifirla
{"op":"reset","deleted":false,"outcome":"reddedildi-onay","expected":"SIFIRLA"}   # veri duruyor
$ … --es op reset --es confirm SIFIRLA
{"op":"reset","deleted":true,"stores":8,"files":6,"failed":[]}                    # süreç bitti
$ … --es op dump   →  profiles:[] allowlist:[] audit:0 downloads:0 watch:0 index:0
$ logcat -s EytbApp | grep "veri sıfırlandı"
I EytbApp: veri sıfırlandı (2026-12-14T01:41:35.680Z)
```

Öncesi: 1 profil "Deniz", 4 kanal, 600 dk, 121 dk kullanım, 6 denetim satırı,
1 indirme (13 MB dizin). Sonrası: boş, `downloads/` dizini yok.
Ekran: `reports/ticket-45/sifirlama-sonrasi-ilk-kurulum.png` (ilk kurulum).
Cihaz sıfırlama sonrası yeniden tohumlandı (PIN `111111`, "Varsayılan" + "Deniz",
3 kanal, 60 dk, 07:00–22:00).
