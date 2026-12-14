# 41: PIN değiştirme

**What to build:** Ebeveyn modunda **PIN'i değiştir**: mevcut PIN → yeni PIN → tekrar.

**Status:** done — 2026-12-14, cihazda `dump` ile kanıtlandı (aşağıdaki kanıt)

## Neden v1'i bloklar

Depo hazır (`ParentStore.savePin`), **ekran yok**. Değiştirilemeyen PIN kilit değil, kutusuna
basılmış şifredir. Unutulan PIN'in tek çıkışı **tüm veriyi silmek** — çocuğun geçmişi, listeleri,
allowlist, bütçe. Bu kabul edilemez bir kayıp.

## Kurallar

- Üç adım tek ekranda: mevcut → yeni → yeni (tekrar). Hata mesajı hangi adımda olduğunu söyler.
- **Deneme merdiveni** (`AttemptLimiter`) yeni PIN'e **sıfırlanır**: `failed_count = 0`,
  `locked_until = null`. Eski PIN'in başarısız denemeleri yeni PIN'i kilitlememeli.
- Değişimden sonra **ebeveyn oturumu kapanır** ve `RelockPolicy` uygulanır: PIN'i az önce
  girdin diye uygulama açık kalmamalı.
- Zayıf PIN reddedilir: 6 hane, tekrar eden (`111111`), sıralı (`123456`). Kurallar `PinHasher`
  ile **aynı yerde** (`:auth`), iki kopya olmaz.
- Kilitliyken (deneme merdiveni dolu) değiştirme **kapalı**: kilitli bir kapıyı açmak, kilidi
  anlamsız kılar.
- Değişim **denetim kaydına** yazılır (`PIN değiştirildi` — değer değil, olay).

## Kabul

- [x] Eski PIN yanlışsa değişmez; sayaç artar (merdiven işliyor)
- [x] Doğru eski PIN + geçerli yeni PIN → kayıt değişir, oturum kapanır
- [x] Zayıf PIN reddedilir, hangi kural olduğu yazar
- [x] Test (`:auth` + `:app`): merdiven sıfırlanıyor, oturum kapanıyor, zayıf PIN reddi
- [x] Cihaz kanıtı: değişimden sonra eski PIN reddediliyor, yeni PIN giriyor; `dump` gösteriyor

## Sonuç

- Kural tek yerde: `auth/PinRules.kt` (6 hane, tekrar eden, sıralı) + `auth/PinChange.kt`
  (kilit, mevcut PIN doğrulaması, merdiven, kayıt). Kurulum (`PinSetup`) ve değiştirme
  (`PinChange`) **aynı** `PinRules.violation()` çağrısını kullanıyor.
- Ekran: `app/PinChangeSection.kt` — `ParentScreen` içinde "Güvenlik" kartı, üç alan tek
  ekranda. Metinler `:app`'te (`pinChangeMessage` / `pinRuleText`); `:auth` dilsiz kaldı.
- Oturum: `ParentSession.changePin` → `Changed` ise `lock()`.
- Kayıt: `ParentStore.recordPinEvent` — `pin_events` halkası, son 10 satır, `Instant|PIN
  değiştirildi`. İçerik kapısının denetim kaydına yazılmadı (o tablo video/kanal kimliği
  taşıyor; ADR-0004 §PIN değiştirme).
- Testler: `:auth/PinChangeTest` (`zayif pin reddedilir` — iki giriş yolu, `eski pin
  yanlissa degismez ve sayac artar`, `degisimden sonra deneme merdiveni sifirlanir`,
  `kilitliyken degistirme kapali`, `yeni pin iki kez ayni degilse degismez`),
  `:app/PinChangeSessionTest` (`degisimden sonra ebeveyn oturumu kapanir`, merdiven
  sıfırlama, yanlış eski PIN, mesajlar).

## Cihaz kanıtı (2026-12-14, `localhost:5555`, yeni `op pin-change`)

| adım | sonuç (`dump.session`) |
|---|---|
| yanlış mevcut `111112` | `note=pin-change wrong-current failures=1`, kayıt değişmedi |
| `111111` → `407281` | `changed`, `failedPinAttempts=1→0`, `pinEvents=[…|PIN değiştirildi]`, `parentUnlocked=false` |
| eski `111111` ile tekrar | `wrong-current failures=1` — eski PIN artık geçmiyor |
| `407281` → `928365` | `changed` — yeni PIN geçiyor |
| zayıf hedef `111111` | `weak ayni-rakam` — kayıt değişmedi |

Cihaz PIN'i **`111111`'e geri kuruldu** (fikstür `op pin`) ve doğrulandı: son adımda
`current=111111` geçti (kural sonra bakıyor), yani kayıt `111111`. Süreç `am force-stop`
ile kapatıldı. Not: `111111` ürün yolundan **yazılamaz** — zayıf PIN kuralına takılır; geri
kurma yalnız debug fikstürüyle mümkün.
