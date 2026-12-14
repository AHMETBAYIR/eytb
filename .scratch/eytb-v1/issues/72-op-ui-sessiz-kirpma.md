# 72: `op ui` etiketi **sessizce** kırpıyordu (44 karakter)

**Status:** done (2026-12-14) · cihazda fark edildi

## Görülen

`tools/ui.sh dump --text` çıktısında kart künyeleri:

```
» This AI Company Has No Shame, Kurzgesagt, 1…     ← 44 karakterde kesik
» Me at the zoo, jawed, 21 yıl önce, 0:19          ← tam
```

Kırpmayı **köprü** yapıyordu (`DebugBridge.UI_LABEL_MAX = 44`), uygulama değil. Ama `…`
gören ajan bunu "uygulama başlığı kesiyor" diye yorumlar — **ben de öyle yorumladım**.
Bu, ticket 68'in düzelttiği şeyi geri getirmiş gibi gösteriyordu.

## Kural (uygulanan)

- Sınır **80** karaktere çıktı (kart künyesi `başlık, kanal, tarih, süre` sığsın).
- Kırpılan düğüm `"cut":true` ile **işaretlenir** — sessiz kırpma yok. Ajan `cut` görürse
  etiketin tamamını `--es match` ile arayabilir.
- `--es match` **zaten** tam etiket üzerinde çalışıyordu (kırpma yalnız yazarken).

## Kabul

- [x] `op ui` çıktısı geçerli JSON (kırpma dalı bozuk JSON üretiyordu — cihazda yakalandı)
- [x] 80 karaktere kadar etiketler tam
- [x] Kırpılan düğümde `"cut":true`
- [ ] Uzun bir başlıkla `tap` → `--es match` ile kesilen kısmın kelimesiyle de bulunur
