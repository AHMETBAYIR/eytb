# 84: 0.3.0 — arka planda oynatma düğmesi (yalnız ses)

**What to build:** Oynatıcıda düğme: basıldığında görüntü bırakılıp yalnız ses çalar; oynatıcıdan
çıkış veya ekran kapanınca ses sürer. **0.3.0**'da, ilk paylaşılan sürümden (0.2.0) sonra
yayınlanır (ADR-0013).

**Blocked by:** 82, 83 (ilk paylaşılan sürüm ve kurulumdan sonra)

**Status:** backlog

Bu, `AGENTS.md`'deki **"Arka planda ses yok"** değişmezini değiştirir (ADR-0013). Değişmez,
özellik yayına girdiğinde güncellenir. Ticket 32'nin kalıcı `backgroundPlaybackAllowed`
varsayımı geçersizdir; bu ticket geçerlidir.

## Davranış

- **Basılmadığında:** bugünkü davranış — oynatıcıdan çıkmak oynatmayı durdurur, bildirim kalkar.
- **Basıldığında:** görüntü bırakılır, yalnız ses çalar; oynatıcıdan çıkışta veya ekran kapanınca
  ses devam eder; bildirimde **duraklat** ve **durdur** var.
- **Tekrar basıldığında:** aynı videonun görüntüsü geri gelir.
- Süre **günlük bütçeye sayılır**; bütçe veya program penceresi bitince oynatma durur, bildirim
  kalkar.
- Video bitince durur; **otomatik oynatma yok**.
- **Oynatma başına**, kalıcı değil: her video için yeniden basılır.

## Açık sorular (uygulama detayı ticket'ta)

- Yalnız sesin teknik biçimi (video izini hiç almamak mı, görüntüyü kapatmak mı?) ve düğmenin
  etiketi/simgesi.
- Bildirimin tam içeriği/simgeleri.
- Ekran kapalıyken/kilidi açıkken düğmeye tekrar basma ve görüntünün geri gelmesi akışı.
- Bütçe göstergesinde arka plandaki sesin nasıl görüneceği.
- 0.3.0'ın versionCode'u.

## Kabul

- [ ] Test: `arka planda dugme varsayilan kapali` — basılmadığında çıkış/arka plan oynatmayı
      durdurur, bildirim kalkar.
- [ ] Test: `dugme acikken yalniz ses calar` ve `tekrar basinca goruntu geri gelir` (aynı video).
- [ ] Test: `arka planda ses butceye sayilir`; bütçe/pencere bitince durur ve bildirim kalkar.
- [ ] Test: `video bitince durur otomatik oynatma yok`.
- [ ] Test: `dugme oynatma basina kalici degil` — yeni video/oynatma başında kapalıdır.
- [ ] Test: bildirimde duraklat ve durdur eylemleri var; durdur oynatmayı ve bildirimi bitirir.
- [ ] `AGENTS.md`'deki "Arka planda ses yok" maddesi yeni kurala göre güncellendi (grep: eski
      ifade yok); Media3 tuzakları (komuttan sonra denetleyiciyi bırakma, özel komutu
      `onConnect`'te ilan etme) korunuyor.
- [ ] Cihaz kanıtı: ekran kapalıyken ses çalıyor; bütçe bitince oynatma duruyor ve bildirim
      kalkıyor; düğme kapalıyken bugünkü davranış. Ölçüm tap değil, `op` köprüsü/log/`dump` ile.
- [ ] Sürüm 0.3.0 olarak yayınlandı (versionCode uygulama detayı ticket'ta).
