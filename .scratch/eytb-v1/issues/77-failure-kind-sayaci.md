# 77: `FailureKind` yerel sayacı + **çelişen yorumun düzeltilmesi**

**Status:** ready-for-agent · **Blocked by:** yok · Kaynak: `§6`

## Ne

Veli ekranında tek satır: **"Bu hafta 3 kez kodek hatası"**. Kaynak: `:playback/PlayerFailure.kt`
zaten saf ve testli (`NO_NETWORK · STREAM_UNRESOLVED · CODEC_UNSUPPORTED`) — video kimliği yok,
kanal yok, serbest metin yok. Yerel sayaç, ağ yok, silinebilir.

## Zorunlu düzeltme

`PlayerFailure.kt`'nin KDoc'u şu an **"oynatıcı hatası geçmişe de denetim kaydına da yazılmaz…
log satırı yeter"** diyor. Sayaç eklemek bu cümleyi yalancı yapar → **yorum aynı commit'te
güncellenecek** (ne sayılıyor, nerede tutuluyor, neden denetim kaydına girmiyor).

## Kabul

- [ ] Test: `failure kind sayaci kimlik tasimaz` (yalnız 3 sabit değer)
- [ ] Test: `sayac haftalik pencereyle sifirlanir`
- [ ] KDoc güncel; çelişki kalmadı (grep: eski cümle yok)
- [ ] Veli ekranında tek satır, çocuk modunda görünmez
