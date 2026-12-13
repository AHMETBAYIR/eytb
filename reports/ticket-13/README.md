# Ticket 13 — Tazelik şeridi ve "yeni videolar": cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug). Tarih: 2026-12-13.

## Ne kanıtlandı

| İddia | Kanıt |
|---|---|
| "Son ziyaret" damgası **kalıcı** ve profil anahtarlı | `dump-restored.json` → `feedVisit`; süreç `am force-stop` sonrası aynı değer okunuyor |
| Feed açıldığında damga **ileri yazılıyor** | aynı gün üç ayrı değer: `07:35:26Z` → `07:38:29Z` → `07:40:46Z` (her açılışta bir yeni damga) |
| "Yeni videolar" bölümlemesi **gerçek veride** çalışıyor | `feed-op.json`: `lastVisit=2026-11-15T00:00:00Z`, 3 kanal, **26 video → new=3, older=23** (3+23=26, video kaybı/tekrarı yok) |
| Yaş etiketi ticket 22 merdiveninden | `feed-op.json` → `ages`: `["5 gün önce","2 hafta önce","3 hafta önce","1 ay önce",…,"21 yıl önce"]` |
| Bölüm sırası tek zaman ekseninde | `feed-op.json` → `order` en yeniden en eskiye; `newIds` listenin **ilk üçü** |
| Şerit allowlist dışı kaynak önermiyor | Şerit yalnız `kanal sayısı · (çevrimdışı) · son güncelleme <yaş>` yazıyor; kod `EytbRoot.FreshnessStrip` |

Damga geriye alınarak "çocuk 4 hafta önce bakmıştı" durumu yeniden üretildi
(`--es op visit --es value <ISO>`), çünkü alternatifi bir gün bekleyip yeni video
yayınlanmasını beklemekti. Op **içerik izni vermiyor**: yalnız bir zaman damgası yazıyor.

## Neyin eksik kaldığı: feed'in **ekran görüntüsü**

Alınamadı. Sebep: aynı cihazda **başka bir agent oturumu** eşzamanlı çalışıyordu —
ekran görüntülerinden birinde o oturumun Termux transkripti göründü
(`am start -n dev.eytb/.MainActivity` + `input tap …` + `dumpsys media_session` döngüsü).
Uygulama benim açılışımdan sonra onların dokunuşlarıyla oynatıcıya gitti, sonra arka plana
düştü. `am start` bütçesi (2) ve ekran görüntüsü bütçesi (4) bu çakışmada tükendi.

Yeniden üretmek için (tek komut, ~10 sn):

```bash
adb -s localhost:5555 shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG \
  --es op visit --es value 2005-01-01T00:00:00Z      # "son ziyaret" geriye
adb -s localhost:5555 shell am force-stop dev.eytb
adb -s localhost:5555 shell am start -n dev.eytb/.MainActivity
#  → "Yeni videolar" başlığı + kart; aşağı kaydırınca "Yeni videolar (1)" hapı
adb -s localhost:5555 shell am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG \
  --es op visit --es value "$(date -u +%Y-%m-%dT%H:%M:%SZ)"   # doğal hâle dön
adb -s localhost:5555 shell am force-stop dev.eytb
```

## Cihaz durumu (bırakılan hâl)

- allowlist: `UCQZc4xaRHJvDwdPegKtNTHQ` (Baklava), `UC4QobU6STFB0P71PMvOGN5A` (jawed) —
  kanıt için geçici eklenen `UCHnyfMqiRRG1u-2MsSQLbXA` (Veritasium) **çıkarıldı**.
- `feedVisit`: bugünün anı (uygulamanın kendi yazacağı değer).
- Süreç: `am force-stop dev.eytb` ile durduruldu.
