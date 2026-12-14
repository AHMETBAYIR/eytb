# 63: Ajan cihaz-testi protokolü `AGENTS.md`'ye

**Status:** ready-for-agent · doküman işi (kod yok)

## Ne (agent-ui-testing.md §5, beş kural)

1. **Önce köprü, sonra seçici, en son görüntü.** `state.json` 3,7 KB / 86 ms · XML 28 KB / 2 s ·
   PNG 76 KB / 0,4 s + görsel token.
2. **Etiketle dokun, hatırlanan koordinatla asla.** (`tools/ui.sh tap "<etiket>"`)
3. **Her eylemden sonra durumu doğrula.** "Dokundum → olmuştur" kanıt değil.
4. **`sleep` yerine koşul bekle** (`ui.sh wait "<etiket>"`), sabit uyku yarış üretir.
5. **Klavyeyi varsayma.** BACK bir kez = klavye kapanır; ikinci BACK gezinir. Görünürlüğü `dump`'tan oku.

Ayrıca: her tur başında **hedef ekranı** `op ui`'den oku; test sonunda `am force-stop dev.eytb` ve
değiştirdiğin her ayarı (döndürme, `wm size`) **geri al**.

## Kabul

- [ ] `AGENTS.md`'de "Cihazda kanıt" bölümü bu beş kuralı ve `tools/ui.sh`'i işaret ediyor
- [ ] Çelişki yok: mevcut "tap değil, debug köprüsü" kuralıyla aynı yönü gösteriyor
