# tools

Yardımcı betikler. Hepsi Termux'ta **yalnız `adb` + coreutils** ile çalışır; ek Python/JVM
katmanı yok.

## `ui.sh` — arayüzü **etiketle** sür (ticket 62)

```bash
tools/ui.sh dump [--match X]            # ekranın kompakt düğüm listesi (JSON, ≤1200 B)
tools/ui.sh find "Geçmiş"               # ilk eşleşmenin merkezi → "540 2273"
tools/ui.sh wait "Henüz indirme yok" 10  # görünene kadar koşul bekle (sabit uyku yok)
tools/ui.sh tap "İndirilenler"          # dokun → ekranın değiştiğini doğrula
tools/ui.sh text "Ara" "kedi"           # alanı odakla, klavyeyi kapat, yaz
tools/ui.sh dump --match indir          # Türkçe katlamalı alt metin süzgeci (İ/ı/I → i)
```

Veri kaynağı **önce uygulamanın kendi köprüsü**: `op ui`, Compose semantik ağacından
**eylemli** düğümleri okur (`label` = `contentDescription`, yoksa `text`; etiket çocuktaysa
`bounds` **tıklanabilir atanın** kutusu). Köprü yoksa (uygulama kapalı / eski build)
`uiautomator dump`'a düşer ve aynı JSON biçimini `awk` ile üretir.

### Neden koordinat yazılmıyor

Cihazda 40 px'lik bir tahmin "İndirilenler" yerine "Ara"yı açtı; bir kaydırma klavyeye
karakter yazdı; iki `BACK` uygulamayı kapattı (`docs/research/agent-ui-testing.md` §5). Bu
betiğin üç kuralı var: **hedef etikettir**, **dokunuştan sonra durum doğrulanır**, **sabit
uyku yok** (en çok N dump, aralarda 0.2–0.4 s).

### Çıkış kodları ve hata durumları

| Durum | Davranış |
|---|---|
| Etiket bulunamadı | `bulunamadı: X` (stderr), **çıkış 1**, dokunma yapılmaz |
| `tap` sonrası ekran aynı | `FAIL: state unchanged`, **çıkış 1** (6 kez yeniden dump) |
| Uygulama önde değil | `uygulama önde değil (tap yapılmadı)`, **çıkış 1** — köprü arka planda da okur, dokunuş **başka** uygulamaya giderdi |
| Bildirim gölgesi odakta | gölge kapatılır (`cmd statusbar collapse`), sonra yeniden denenir |
| Klavye açık | `text`/`tap` önce klavyeyi kapatır (tek `BACK`, sonra `ESC`), sonra dokunur |
| Ne köprü ne uiautomator | `arayüz okunamadı`, **çıkış 1** |
| Bilinmeyen argüman | kullanım metni, **çıkış 2** |

Teşhis satırları **stderr**'e gider (`bytes=`, `nodes=`, `steps=`, `found=`, `node=`), stdout
yalnız JSON/koordinat. `steps=N` gerçekten kaç adb çağrısı yapıldığını söyler (ölçüm, tahmin
değil). Cihaz/hedef `ADB`, `EYTB_SERIAL` (varsayılan `localhost:5555`), `EYTB_PKG` ile değişir.

### Ölçülen (2026-12-14, `dev.eytb` debug, 1080×2376)

| Artefakt | Bayt | Süre | Adb adımı |
|---|---:|---:|---:|
| `ui.sh dump` (feed, eylemli-only) | **1 038** (14 düğüm) | ~90 ms | 2 |
| `ui.sh find "Varsayılan"` | 46 (koordinat) | ~60 ms | 1 |
| `uiautomator dump` (aynı ekran) | 28 118 | 2 050 ms | 2 |
| `screencap` PNG | 76 614 | 408 ms | 1 |

`am start` gerekmez: köprü uygulama arka plandayken de okur (ama **dokunmaz**, bkz. yukarıdaki
odak kuralı). Bitirişte `am force-stop dev.eytb` alışkanlığı korunur.

## `copyflow.sh` / `vendored.sh`

Flow kaynağından kod kopyalama ve vendor'lanmış dosya yenileme; kendi başlıklarında anlatılıyor.
