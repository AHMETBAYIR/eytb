# 62: `tools/ui.sh` — etiketle dokun, koşul bekle

**Status:** done (cihaz kanıtının bir kısmı kilit yüzünden beklemede) · kanıtı zaten var

## Neden

Koordinatla dokunmak bugün üç kez yanlış yere gitti (arama açıldı, klavyeye basıldı, uygulamadan
çıkıldı). Ajan kanıtı: scratch betiği `$TMPDIR/ui.sh tap "İndirilenler"` → `(634 192)` ve doğru
sayfa; **1 bash turu**, 5 adb adımı. Koordinat yolu: ≥2 görsel tur, ~154 KB.

## Ne

`tools/ui.sh` (repo içinde, test edilebilir):

```
ui.sh dump [--match X]        # op ui (varsa) yoksa uiautomator dump → kompakt JSON
ui.sh find "<etiket>"          # ilk eşleşen düğümün merkezi
ui.sh wait "<etiket>" [sn]     # koşul: düğüm görünene kadar bekle (sleep YOK)
ui.sh tap "<etiket>"           # bul → merkeze dokun → ekran değişti mi doğrula
ui.sh text "<etiket>" "<metin>"# alana yaz (klavye açıksa önce kapat)
```

Kurallar: etiket **alt dizgi** eşleşmesi (Türkçe büyük/küçük harf dahil), eşleşme yoksa
**hata kodu ≠ 0** (sessiz geçmez), ve her `tap` sonunda `dump` ile durum doğrulaması.

## Kabul

- [ ] `ui.sh tap "İndirilenler"` → indirilenler sayfası; `ui.sh wait "Henüz indirme yok"` → 0
- [ ] Eşleşmeyen etiket → çıkış kodu 1 + "bulunamadı: X" ve **hiçbir dokunuş yapılmaz**
- [ ] `ui.sh tap` klavye açıkken yanlış yere dokunmaz (önce `dump` ile klavye durumu)
- [ ] `tools/README.md`'de 5 satırlık kullanım + `AGENTS.md`'ye protokol maddeleri
