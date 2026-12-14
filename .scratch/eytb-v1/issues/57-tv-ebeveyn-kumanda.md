# 57: TV — ebeveyn ekranı ve PIN, yalnız kumandayla

**Status:** ready-for-agent · **Blocked by:** 55

## Neden kritik

TV'de metin klavyesi açan her ayar, **kilitli bir kapıdır**. Ebeveyn kanal ekleyemez, bütçe
giremez, PIN belirleyemezse ürün TV'de kurulamaz.

## Ne

- `PinField` **gizlenir**; `PinPad` `focusGroup` + ilk odak "1"; 6 hane girilince otomatik doğrulama.
- Bütçe **stepper** (−15/−5/+5/+15), pencere **28 duraklı seçici** (24 saat × 4 çeyrek).
- Kanal ekleme: **dosyadan içe aktarma** (ticket 15'in yolu) veya indeksten seçim — serbest metin yok.

## Kabul

- [ ] Yalnız `DPAD_UP/DOWN/LEFT/RIGHT/CENTER/BACK` ile: PIN gir, bütçeyi 60→90 dk yap,
      pencereyi 18:00–20:00 yap; `state.json` üç değeri de doğrular
- [ ] `dumpsys input_method` → IME **hiç açılmadı**
- [ ] Metin alanına bağımlı hiçbir ebeveyn işlemi kalmadı (liste testi)
