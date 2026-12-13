# 41: PIN değiştirme

**What to build:** Ebeveyn modunda **PIN'i değiştir**: mevcut PIN → yeni PIN → tekrar.

**Status:** ready-for-agent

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

- [ ] Eski PIN yanlışsa değişmez; sayaç artar (merdiven işliyor)
- [ ] Doğru eski PIN + geçerli yeni PIN → kayıt değişir, oturum kapanır
- [ ] Zayıf PIN reddedilir, hangi kural olduğu yazar
- [ ] Test (`:auth` + `:app`): merdiven sıfırlanıyor, oturum kapanıyor, zayıf PIN reddi
- [ ] Cihaz kanıtı: değişimden sonra eski PIN reddediliyor, yeni PIN giriyor; `dump` gösteriyor
