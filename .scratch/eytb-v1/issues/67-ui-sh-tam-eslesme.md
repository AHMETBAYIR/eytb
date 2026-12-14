# 67: `ui.sh tap` alt dizgi eşleşmesi yanlış düğümü seçiyor

**Status:** ready-for-agent · küçük, cihazda yakalandı

## Cihazda ölçülen (2026-12-14, kilit açıkken)

```
./tools/ui.sh tap "İçe aktar"
→ node={"label":"Liste içe aktar","role":"text",...}   ← kart BAŞLIĞI, düğme değil
```

Alt dizgi + ilk eşleşme yüzünden `"İçe aktar"` etiketi önce `"Liste içe aktar"` başlığına
takıldı; gerçek düğme `role=button` olan düğümde kaldı. Sonuç: dokunuş başlığa gitti, içe
aktarma **çalışmadı** ve kanıt 3 tur gecikti.

## Kural (sıralı tercih)

1. **Tam eşleşme** (`label == aranan`) — Türkçe büyük/küçük harf duyarsız.
2. Aynı etiketten birden fazla varsa **`role=button`/`tab`** olan önce.
3. Hiçbiri yoksa alt dizgi; **birden fazla eşleşirse hata** (`belirsiz: N eşleşme: ...`),
   çıkış 2, **dokunma yok** — sessizce ilkini seçmek bugünkü hatanın kaynağı.

## Kabul

- [ ] `tap "İçe aktar"` → `role=button` olan `[62,1371,1018,1474]`'e dokunur
- [ ] `tap "aktar"` (iki eşleşme) → çıkış 2, "belirsiz" mesajı, dokunma yok
- [ ] `tap "JSON ya da satır listesi"` → alana odaklanır (tam eşleşme yolu)
- [ ] Aynı senaryo cihazda: içe aktarma **çalışır**, özet satırı görünür
