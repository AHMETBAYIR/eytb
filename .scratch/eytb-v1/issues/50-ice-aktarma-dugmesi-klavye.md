# 50: İçe aktarma düğmesi klavyenin altında kalıyor

**Status:** ready-for-agent · küçük

## Cihazda görülen

`Liste içe aktar` alanına yazarken **İçe aktar** düğmesi klavyenin altında kalıyor; kullanıcı
klavyeyi kapatmadan düğmeye ulaşamıyor. (Ekran: `reports/device-round/d5-import.png`.)

## Kural

- Ebeveyn ekranının kaydırılabilir içeriğine `imePadding()`; düğme klavye açıkken de görünür
  ya da alanın hemen altında kalır.
- Klavyedeki **"bitti/enter"** tuşu da içe aktarmayı tetikleyebilir (`ImeAction.Done` →
  `onImport`), böylece düğmeye uzanmak gerekmez.
- Aynı sorun `Kanal ekle` kartında var mı bakılır (`Bul ve ekle`).
