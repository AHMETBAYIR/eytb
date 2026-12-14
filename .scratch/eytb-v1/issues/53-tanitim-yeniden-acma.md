# 53: Tanıtımı ebeveynden yeniden açma

**What to build:** Ebeveyn → **Tanıtımı yeniden gör**.

**Status:** ready-for-agent · **Blocked by:** 52

## Neden

Tek seferlik tanıtım, ikinci veliye (ya da PIN'i sonradan öğrenen ebeveyne) hiçbir şey anlatmaz.
"Bir kez göster ve unut" yerine **yeniden açılabilir** olmalı.

## Ne

- `Screen.Intro`; `backTarget` tablosuna `Screen.Intro -> Screen.Parent`; `Screen.isChild`
  listesine ekleme (`EytbRoot.kt:187-226`).
- Ebeveyn ekranında `Tanıtım` kartı ("Görünüm"den sonra, `ParentScreen.kt:837`).

## Kabul

- [ ] Ebeveyn → "Tanıtımı yeniden gör" → aynı iki ekran; `Atla`/son düğme → **Ebeveyn**'e döner
- [ ] Yeniden açma `intro_seen`e **yazmıyor** (dump öncesi/sonrası aynı), PIN sormuyor, veri değiştirmiyor
- [ ] `backTarget` tablo testi yeni satırı okuyor; `isChild` kapsam testi tanıtımı kapsıyor
- [ ] `Screen.Gate` gibi kapanan ekranlar listesine giriyor (bütçe/pencere kilidi)

## Cihaz

Ebeveyn → Tanıtım → cihaz geri tuşu → Ebeveyn (`05-geri.png`); `dump` iki kez, `seen` değişmemiş.
