# 68: Kart künyesi tutarsız — bazı kartlarda tarih/süre var, bazılarında yok

**Status:** ready-for-agent · erişilebilirlik/okunabilirlik

## Cihazda görülen (`op ui`, kanal sayfası)

```
"Are Rogue Waves Real?, 2 hafta önce, 28:04"     ← başlık + tarih + süre
"Stealth is so much weirder than I thought..…"   ← yalnız başlık, üstelik '…' ile kesik
```

Aynı listede iki kart **farklı şey söylüyor**. TalkBack kullanıcısı için bu, "bazı videoların
süresi yok" gibi okunur — oysa veri var.

## Kural

- Tek bir `cardCaption` üreticisi (ticket 18'in `CardAccessibility.kt`'si) **her** kart için
  aynı alanları aynı sırada üretir: `başlık, kanal, tarih, süre`.
- **Kesme yok**: başlık 2 satıra sığmıyorsa görsel olarak kesilir, **semantik etikette
  kesilmez** (`…` eklenmez).
- Süre bilinmiyorsa **alan atlanır**, uydurulmaz (ticket 20'nin `"--:--"` kararıyla aynı çizgi).
- Aynı kural 5 yerde: feed ızgarası, kanal sayfası, Geçmiş, İndirilenler, kuyruk kartı.

## Kabul

- [ ] `op ui` çıktısında aynı ekrandaki tüm kartlar aynı alan kümesini taşır
- [ ] Hiçbir etiket `…` ile bitmez
- [ ] Test: `kart etiketleri ayni alanlari ve sirayi izler` (saf `cardCaption` testi, 5 varyant)
