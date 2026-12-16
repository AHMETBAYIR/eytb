# tools

Yardımcı betikler. Hepsi Termux'ta **yalnız `adb` + coreutils** ile çalışır; ek Python/JVM
katmanı yok.

## `ui.sh` — arayüzü **etiketle** sür (ticket 62)

```bash
tools/ui.sh dump [--text] [--match X]   # ekranın kompakt düğüm listesi (JSON, eylemli-only ≤1200 B)
tools/ui.sh dump --text                 # + düz metin düğümleri (kopya doğrulaması, ≤3500 B)
tools/ui.sh find "Geçmiş"               # çözülen düğümün merkezi → "540 2273"
tools/ui.sh wait "Henüz indirme yok" 10  # görünene kadar koşul bekle (sabit uyku yok)
tools/ui.sh tap "İndirilenler"          # dokun → ekranın değiştiğini doğrula
tools/ui.sh text "Ara" "kedi"           # alanı odakla, klavyeyi kapat, yaz
tools/ui.sh dump --match indir          # Türkçe katlamalı alt metin süzgeci (İ/ı/I → i)
tools/ui.test.sh                        # çözüm sırası + bayraklar, **cihazsız** (9 iddia)
```

Veri kaynağı **önce uygulamanın kendi köprüsü**: `op ui`, Compose semantik ağacından
**eylemli** düğümleri okur (`label` = `contentDescription`, yoksa `text`; etiket çocuktaysa
`bounds` **tıklanabilir atanın** kutusu). Köprü yoksa (uygulama kapalı / eski build)
`uiautomator dump`'a düşer ve aynı JSON biçimini `awk` ile üretir.

### Hangi düğüm seçilir (ticket 67)

Cihazda ölçülen kusur: `ui.sh tap "İçe aktar"` **kart başlığını** (`Liste içe aktar`,
`role=text`) tutuyordu — eski kural "alt metin + ilk eşleşme"ydi, düğme (`role=button`) hiç
çözülmüyordu ve içe aktarma **çalışmıyordu**. Yeni sıra:

1. **tam** etiket eşleşmesi (Türkçe katlamalı: `İ/ı/I→i`; diyakritikler **yazıldığı gibi**,
   `ç≠c`). Katlama `--match` ile aynı — ikisi tek kuralı paylaşıyor;
2. tam eşleşenler arasında **eylemli rol** yeğlenir: `button`/`tab`/`field`/`checkbox`… düz
   `text`'e karşı (aynı etiket hem başlıkta hem düğmede geçebiliyor);
3. tam eşleşme yoksa **alt metin** — tek eşleşme çözülür;
4. **iki ya da daha çok eşit aday ⇒ `belirsiz: N eşleşme: <etiketler>`, çıkış 2, dokunma
   yok.** Aynı düğümün iki kez yazılması belirsizlik sayılmaz (etiket+rol+kutu ile dedupe).

Alt metinde rol yeğlemesi **bilerek yok**: `"aktar"` hem `İçe aktar` düğmesini hem `Liste içe
aktar` başlığını tutar; hangisi olduğunu tahmin etmek 67'nin ta kendisiydi — dar bir etiket
yazmak çağıranın işi. Hedef ağacı **metin düğümleriyle** okunur (`op ui --es text true`),
yoksa başlıklar hiç görünmez ve rol yeğlemesi tersine dönerdi.

### `--text`: kopyayı doğrulamak (ticket 69)

`op ui` varsayılan olarak **eylemli** düğümleri yazar; "Kaldığın yerden" gibi bir **başlığın**
ekranda olduğunu kanıtlamak için ajan `uiautomator dump`'a (28 KB, ~2 s) düşüyordu. Artık
`--es text true` düz metin düğümlerini (`role:text`) de yazar, tekrarsız. `ui.sh dump --text`
bunu kullanır. Varsayılan modun sözleşmesi (≤1200 B) **değişmedi**; metin modu 3500 B'ye
kadar çıkar ve sınırı aşarsa **kırpmaz** — `cok buyuk: N bayt > 3500 … --es match ile daraltin`
hata döner (yarım liste "kopya yok" diye yanlış kanı üretirdi). `ui.sh` bu hatayı görüp
eylemli düğümlere düşer, yani dokunma yolu çalışmaya devam eder.

### Neden koordinat yazılmıyor

Cihazda 40 px'lik bir tahmin "İndirilenler" yerine "Ara"yı açtı; bir kaydırma klavyeye
karakter yazdı; iki `BACK` uygulamayı kapattı (`docs/research/agent-ui-testing.md` §5). Bu
betiğin üç kuralı var: **hedef etikettir**, **dokunuştan sonra durum doğrulanır**, **sabit
uyku yok** (en çok N dump, aralarda 0.2–0.4 s).

### Çıkış kodları ve hata durumları

| Durum | Davranış |
|---|---|
| Etiket bulunamadı | `bulunamadı: X` (stderr), **çıkış 1**, dokunma yapılmaz |
| **Belirsiz hedef** (2+ eşit aday) | `belirsiz: N eşleşme: <etiketler>` (stderr), **çıkış 2**, **dokunma yapılmaz** |
| `--text` bütçesi (3500 B) aşıldı | köprü `cok buyuk…--es match ile daraltin` döner; `ui.sh` eylemli düğümlere düşer, kırpma yok |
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
| `ui.sh dump` (feed, eylemli-only) | **978** (13 düğüm) | ~90 ms | 1 |
| `ui.sh dump --text` (feed) | **1 255** (17 düğüm) | ~120 ms | 1 |
| `ui.sh find "Varsayılan"` | 46 (koordinat) | ~60 ms | 1 |
| `uiautomator dump` (aynı ekran) | 28 118 | 2 050 ms | 2 |
| `screencap` PNG | 76 614 | 408 ms | 1 |

**Metin modunun sınırı** 3500 B: feed 1 255 B (17 düğüm) — yani sınır rahat; aşılırsa köprü
kırpmaz, `cok buyuk: … --es match ile daraltin` döner. Varsayılan mod 978 B (13 düğüm) ile
1200 B sözleşmesinin altında kaldı.

**Çözüm ölçümü (ticket 67, cihazda):** `tap "İçe aktar"` → `role=button`; `tap "aktar"` →
`belirsiz: 2 eşleşme: Liste içe aktar,İçe aktar`, **çıkış 2**, ekran `cksum`'ı değişmedi.

`am start` gerekmez: köprü uygulama arka plandayken de okur (ama **dokunmaz**, bkz. yukarıdaki
odak kuralı). Bitirişte `am force-stop dev.eytb` alışkanlığı korunur.

## `copyflow.sh` / `vendored.sh`

Flow kaynağından kod kopyalama ve vendor'lanmış dosya yenileme; kendi başlıklarında anlatılıyor.

## `release.sh` — sürüm adımlarını tek komuta al (ADR-0023)

```bash
tools/release.sh 0.6.0 11                        # testler → bump → imzalı release → doğrula → tag/push/gh release → sha256sum -c
tools/release.sh 0.6.0 11 --notes-file notes.md  # özel release notu
tools/release.sh 0.6.0 11 --skip-tests           # test adımını atla
tools/release.sh 0.6.0 11 --no-push              # yalnız yerel: bump commit + doğrulama
```

Durdurucu kontroller: temiz ağaç, master dalı, `~/.eytb-keys/passwords.env` varlığı (değerler
**yazdırılmaz**), `release signing ENABLED` satırı (daemon ortamı taşımadığı için `--no-daemon`
şart), `apksigner` v2+v3 `true`, sertifika `dba0b010…` (farklıysa durur), `aapt2` sürüm
eşleşmesi, indirilen varlığın `sha256sum -c` doğrulaması. Elle sürüm adımlarının yerini alır
(`docs/release-runbook.md` ilkeleri aynen geçerli).

## `device-proofs.sh` — cihaz kanıtı primitifleri (ADR-0023)

```bash
tools/device-proofs.sh state                        # son state.json
tools/device-proofs.sh dbg dump                     # genel köprü çağrısı (op + ekstralar)
tools/device-proofs.sh tracks j6F-bXTR2K0           # op tracks → state.json değişince bas
tools/device-proofs.sh tracks j6F-bXTR2K0 video-93  # seçili kaliteyle
tools/device-proofs.sh tracks j6F-bXTR2K0 video-243  # SABR (VP9) seçili: sabr{…} alanı
tools/device-proofs.sh dbg po --es video j6F-bXTR2K0 # WebPO token kanıtı (var/yok, uzunluk, süre)
tools/device-proofs.sh appearance datasaver off
tools/device-proofs.sh ui tap "Kanallar"            # tools/ui.sh'a devreder
tools/device-proofs.sh logs "kaynak hazır"          # Eytb* log süzgeci
tools/device-proofs.sh screenshot /…/shot.png
tools/device-proofs.sh install                      # assembleDebug + install -r -t
```

**SABR kanıtı (0.9.1, ADR-0033):** `op tracks` çıktısında `sabr{videoItag,audioItag,token,tokenLen,visitor}`
yalnız SABR seçiliyken (`--es option video-243`) görünür; token **yazılmaz** (var/yok + uzunluk).
`op po --es video <id>` token üretimini tetikler ve `{"token":true,"tokenLen":120,"ms":…}` döner —
ikinci çağrı önbellekten gelir (ölçülen: sayfa akışı ilk üretim, sonra ~0 ms).
SABR satırları menüde her zaman görünür (0.10.1: token seçim anında üretilir); token yoksa
SABR'lı seçim HLS/direct'e düşer (0.9.1'in "hiç görünmez" kuralı kalktı — ADR-0033 ek).
Yalnız debug köprüsü; release'te yok (`BridgeOpsReleaseTest` bekçisi).

Köprü çağrıları `state.json` **değişene kadar** bekler (nanosaniye mtime + içerik özeti;
`before` broadcast'ten önce alınır — önbellekli hızlı yanıtlar kaçmasın diye). `op ui` tabanlı
eylemler `tools/ui.sh`'ta kalır (etiket-eşleşme kuralları tek yerde).

## `assert-emulator.sh` — seri adı gerçekten emülatör mü? (2026-12-16)

```bash
tools/assert-emulator.sh                 # EYTB_EMU / emulator-5554
tools/assert-emulator.sh localhost:5555  # belirli seri
```

`ro.boot.qemu=1` değilse çıkış 1 ve gerekçe (model, seri numarası) yazılır; her cihaza yalnız
`getprop` atar. **Neden:** `emulator-5554` bir zaman gerçek emülatördü; sonra aynı ad fiziksel
telefonun takma adı oldu (`localhost:5555` ve `127.0.0.1:5555` ile aynı cihaz). Buna güvenen bir
ajanın `uninstall`'ı telefondaki release'i ve kullanıcı verisini sildi (AGENTS.md "Cihaz ayarları").
**Kural:** bir cihaza debug kurulacak/uygulama kaldırılacaksa önce bu betik; çıkış 1 ise dur.

## `emulator-test.sh` — instrumentation testleri emülatörde (ADR-0024)

```bash
tools/emulator-test.sh                              # :index-room LocalFtsIndexDeviceTest (14)
tools/emulator-test.sh index-room 'dev.eytb.index.room.*'
```

Neden `connectedDebugAndroidTest` değil: Gradle'ın `$ANDROID_HOME/platform-tools/adb`'si bu
Termux ortamında çalışmıyor (`Could not determine adb version`) ve bağlı fiziksel telefon +
wifi takma adları + emülatör birlikte görülünce testler kullanıcının telefonuna kurulmaya
çalışıyor (`INSTALL_FAILED_DUPLICATE_PACKAGE`). Betik yalnız `emulator-5554`'e `assembleDebugAndroidTest`
APK'sını kurar ve `am instrument` ile koşar (ölçüldü: **14 test, 0 hata, 0.16 sn**).
