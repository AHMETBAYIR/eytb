# 74: Yerel yazıcı — parmak izi dedupe + boyut tavanı

**Status:** ready-for-agent · **Blocked by:** 73 · Kaynak: `§8.2`

## Kural

- Çökme **dosyaya** yazılır (`filesDir/crash/`), ağ yok.
- **Parmak izi başına tek dosya**, sayaç `×N`; 100 aynı çökme → **1 dosya**, ~2 KB.
- Tavan: **3 dosya × 64 KB = 192 KB**; aşılırsa en eski **silinir** (disk doldurma yok).
- Çökme döngüsü koruması: aynı parmak izi 60 saniyede 5'ten fazla olursa yazma durur, sayaç artar.
- Yükleme **yok**. Dışa aktarma veli PIN'i arkasında (`FileProvider` + `ACTION_SEND`).

## Kabul

- [ ] Test: `ayni cokme tek dosyada sayilir`
- [ ] Test: `tavan asilinca en eski silinir`
- [ ] Test: `cokme dongusu disk doldurmaz`
- [ ] Cihaz: köprüden kasıtlı çökme (`op crash`), dosya oluşuyor, boyut raporlanıyor
