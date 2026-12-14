# 51: `intro_seen` bayrağı + saf tanıtım durum makinesi (arayüz yok)

**What to build:** Tanıtımın **durumu**, arayüzden önce. `docs/research/onboarding-first-run.md` §4.

**Status:** ready-for-agent · **Blocked by:** yok

## Neden ayrı ticket

Ekran çizmeden önce "gösterilmeli mi, hangi ekran, geri nereye" sorularının **saf** cevabı olmalı.
Aksi halde bayrak mantığı iki ekrana kopyalanır ve biri diğerinden kayar (bu projede bir kez oldu).

## Ne

- `:app` içinde Android'siz `IntroFlow`: `IntroScreen.Welcome | HowItWorks`, `advance()`,
  `skip()` (ikisini birden geçer), `back(): IntroScreen?` (ilk ekranda `null` → sistem geri).
- `ParentStore.introSeen()/markIntroSeen()` — **cihaz düzeyinde** bayrak (`intro_seen`).
  Profil düzeyinde değil: ilk açılışta profil **yok**, ikinci çocuk tanıtımı tekrarlardı.
- `AppContainer` delegeleri + `bump()`; `dump`'ta `"intro":{"seen":false}`.
- Debug op `op intro --es seen true|false` (yalnız debug, ~4 satır).

## Kabul

- [ ] `tanitim ilk acilista baslar` · `atla iki ekrani birden gecer` · `ilk ekranda geri sisteme kalir`
      · `bayrak cikista bir kez yazilir` · `sifirlama sonrasi tanitim yine gelir`
- [ ] `ResetPlanTest` **değişmedi** ve yeşil (bayrak mevcut `ParentStore` dosyasında yaşıyor)
- [ ] `PinState.Ready` iken, `introSeen` ne olursa olsun tanıtım çizilmiyor (saf karar testi)

## Cihaz

`dump` → `"intro":{"seen":false}` → `op reset --es confirm SIFIRLA` → yine `seen:false` →
`op intro --es seen true` → `seen:true` ve açılışta tanıtım yok.
