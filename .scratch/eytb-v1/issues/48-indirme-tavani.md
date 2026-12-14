# 48: İndirme, oynatıcının kalite tavanını yok sayıyor

**What to build:** İndirme seçenekleri, ebeveynin belirlediği **kalite tavanını** uygulasın.

**Status:** ready-for-agent

## Sorun (ticket 33 uygulanırken bulundu)

Oynatıcıda `streamHeightCap()` var (veri tasarrufu / ebeveyn kararı) ve her oynatmada uygulanıyor.
Ama indirme seçenekleri **tüm** çözünürlükleri listeliyor: cihazda 2160p AV1 ≈742 MB göründü.
Tavan 720p ise bu liste tavanla çelişiyor — çocuk 742 MB'lık bir indirme başlatabilir.

## Kural

- `downloadOptions`, kapının **aynı** tavan parametresini kullanmalı (`streamHeightCap()`).
- Tavan üstündeki seçenekler listelenmez (devre dışı + "tavan 720p" notu değil — **hiç
  gösterilmez**; tıklanınca reddeden bir satır göstermek yalan olur).
- Ses-only seçenekler tavandan etkilenmez (boyutları küçük, ses tavanı yok).
- Tavan değişince liste **anında** tazelenir (anahtar: tavan + allowlist revizyonu).

## Kabul

- [ ] Test: `tavan 720p iken 1080p ve uzeri listelenmez`
- [ ] Test: `ses only tavan ustunde de listelenir`
- [ ] Test: `tavan degisince liste tazelenir`
- [ ] Cihazda: tavan 720p → popup'ta en yüksek seçenek 720p
