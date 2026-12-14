# 52: İki tanıtım ekranı + `Atla` + ilk kurulum yönlendirmesi

**What to build:** `docs/research/onboarding-first-run.md` §3 ekranları.

**Status:** ready-for-agent · **Blocked by:** 51

## Ekranlar

1. **Karşılama** — *"Listede olmayan video açılmaz."* Tek cümle + `Başla`.
2. **Nasıl çalışır** — üç ayar: **Kanallar** · **Günlük süre** · **İzleme saati** + `PIN belirle`.

**`Atla`** üst barın **sağında** (`EytbChrome.kt` `actions` slotu), 48 dp, **iki ekranda aynı yerde**,
hiç gizlenmiyor/devre dışı kalmıyor. Tek dokunuş **tanıtımın tamamını** atlar → **PIN ekranı**.
(Flow'un `Skip`'i her basışta tek adım ilerletiyor ve WELCOME'da gizli — bu yüzden kopyalanmadı.)

## Davranış

- Yalnız `PinState.NeedsSetup` dalında (`EytbRoot.kt:257-288`); çocuk hiçbir zaman görmez.
- **PIN kaydından sonraki ilk durak `Ebeveyn` sekmesi** (bugün `Watch`) — veli boş feed'e değil,
  kanal ekleyeceği yere düşmeli.
- Döndürmede ekran korunur (`rememberSaveable`), `Atla` kaybolmaz.

## Kopya

Flow'un `ui/screens/onboarding/*` dosyalarından **~41 satır** uyarlanır (mizanpaj/ilerleme
göstergesi/şekil-hareket), **~280 satır bizim**. Ayrıntı: doküman §2 (kopya envanteri) ve
`docs/ATTRIBUTION.md` satırı.

## Kabul

- [ ] Üç yol (Başla→…, PIN belirle, Atla) da tek bayrak yazımıyla bitiyor
- [ ] `Atla` iki ekranda aynı yerde, 48 dp, hiç devre dışı değil
- [ ] `PinState.Ready` cihazda tanıtım hiç çizilmiyor
- [ ] PIN sonrası açılan sekme `Ebeveyn`

## Cihaz (telefon)

Taze kurulum → `reports/ticket-52/01-karsilama.png`, `02-atla-konumu.png` → `Atla` → `03-pin.png`
→ PIN kaydet → `04-ebeveyn.png`; `dump` `"intro":{"seen":true}`; force-stop + aç → tanıtım yok.
Döndürme: `user_rotation 1` → aynı ekran → **eski değere geri al**.
