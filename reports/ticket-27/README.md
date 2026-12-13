# Ticket 27 — İndirilenler sayfası: cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug). Tarih: 2026-12-13.
Aktif profil: `p-444ed469` (**Deniz**). İkinci profil `default` (**Varsayılan**).

## Ne kanıtlandı

| İddia | Kanıt |
|---|---|
| İndirilen video sayfada **listeleniyor** | `01-indirilenler.png`: satır `Me at the zoo`, künye `jawed · 240p · 999 kB · 13:39` (ekran görüntüsünde kodek henüz kırpılmamıştı — aşağıdaki nota bak), durum `İndirildi`, süre rozeti `0:19`; üstte **"İndirilen videolarda altyazı yok."** |
| Sayfa **profil başına** (ADR-0006) | `02-indirilenler.png`: **Varsayılan** profilinde aynı sayfa boş ("Henüz indirme yok"); Deniz'te 1 indirme. `dump-*.json` → `downloads.profile = p-444ed469` |
| İndirme **gerçekten** yapıldı (sahte satır değil) | logcat: `mux tamam: jNQXAC9IVRw.mp4 1022933 B, 807 ms, video=transmux(2) audio=transmux(2)`; diskte `downloads/p-444ed469/jNQXAC9IVRw.mp4` = 1 022 933 B; `dump` → `usedBytes 1022933`, `files 1` |
| **Kanal çıkarılınca satır kaybolur ve oynanamaz** (ticket 10) | `dump-before.json` → `listed=true, playable=true, reason=-` · `--es op unallow --es channel UC4QobU6STFB0P71PMvOGN5A` · `dump-after-unallow.json` → **`listed=false, playable=false, reason=CHANNEL_NOT_ALLOWED`**, `files=1`, `records=1`, `usedBytes` **aynı** |
| **Silinmez, gizlenir** — kanal geri gelince indirme döner | `dump-restored.json` (`--es op allow --es channel … --es name jawed`) → `listed=true, playable=true, hidden=0`, `usedBytes` yine **1022933** (yeniden indirme yok) |
| Eski tek köklü indirmeler **devralındı** (ADR-0006 taşıma) | logcat: `EytbDownloads: devralma: 1 dosya p-444ed469 profiline taşındı`; devralınan satır `Me at the zoo` = ticket 09'dan kalan `FAILED` kayıt |

Ölçülen sayılar (`dump`):

| | allowlist | records | hidden | listed | playable | reason |
|---|---|---|---|---|---|---|
| önce | 3 | 1 | 0 | ✅ | ✅ | `-` |
| jawed çıkarıldı | 2 | 1 | 1 | ❌ | ❌ | `CHANNEL_NOT_ALLOWED` |
| geri eklendi | 3 | 1 | 0 | ✅ | ✅ | `-` |

## Ekran görüntüleri hakkında dürüst not

`01-indirilenler.png`, `02-indirilenler.png` — ikisi de sayfayı gösteriyor. **`01` bir
düzeltmeden önce çekildi**: künye satırında kalite etiketi kodek ile birlikte
(`240p avc1.4D400C`) yazıldığı için tarih kırpılıyordu (`… · 1…`). Düzeltme
(`DownloadRowText.detailText` → `quality.substringBefore(' ')`) ve 12 birim testi sonrası
yeniden derlendi, ama **yeniden ekran görüntüsü alınmadı**: cihazın sahibi bu sırada
Termux'u kullanıyordu ve `am start` bütçesi (2) dolmuştu. Yani `01`'de tarih görünmüyor;
son APK'da görünür ve `DownloadRowTextTest` bunu doğruluyor.

## Yeniden üretmek (tek blok, ~40 sn)

```bash
D="adb -s localhost:5555 shell"
$D am start -n dev.eytb/.MainActivity
$D am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op download --es video jNQXAC9IVRw
sleep 20
$D am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op dump
$D cat /storage/emulated/0/Android/data/dev.eytb/files/debug/state.json   # downloads.rows
# → İzle başlığındaki indirme simgesi → İndirilenler
$D am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG \
  --es op unallow --es channel UC4QobU6STFB0P71PMvOGN5A                     # → listed=false
$D am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG \
  --es op allow --es channel UC4QobU6STFB0P71PMvOGN5A --es name jawed       # geri al
$D am force-stop dev.eytb
```

## Neyin doğrulanmadığı

- **"İndiriliyor %42" satırı cihazda görülmedi.** Video 19 saniyelik ve indirme ~3 saniyede
  bitti; araya girip yakalamak için `--es op download` + ekran görüntüsü yarışı gerekirdi.
  İlerleme etiketi birim testle doğrulanıyor (`DownloadRowTextTest`): yüzde, kalan MB,
  "%100 yazmama", toplam bilinmiyorken yüzdesiz "İndiriliyor…".
- **İndirilmiş dosyanın oynatılması** bu ticket'ta cihazda uçtan uca denenmedi: satıra
  dokunmak `Screen.Player`'a gidiyor, oynatıcı da akışları **kapıdan/ağdan** çözüyor
  (`PlaybackService.resolveStreams`). Yerel dosyayı oynatma bağlantısı (`LocalPlaybackGate`
  → `muxedFile`) henüz oynatma yoluna takılmamış — bu ticket'ın kapsamı dışı ve **açık bir
  eksik** olarak duruyor. Kapı kararı (`playable`) yine de doğru: iptal edilen indirme
  `playable=false` dönüyor.
