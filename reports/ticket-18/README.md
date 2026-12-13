# Ticket 18 — denetim kaydı ve veli özeti · cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug APK). Tarih: 2026-12-13.

## Ne değişti

Ebeveyn ekranındaki "Bugün" bölümü **zaten vardı** (toplam + kanal başına + "kanal
bilinmeyen: N dk (feed'de gezinme)"). Bu ticket'ta eklenen tek şey **reddedilen
denemelerin denetim kaydı** ve o kaydın ekranı:

- `:gate` — kapı ret verdiğinde isteğe bağlı bir `DenialRecorder` çağrılıyor; **karar
  değişmiyor**, yazıcı patlasa bile `ContentDenied` aynı gerekçeyle fırlıyor.
- `:app` — `SqliteDenialLog` (`eytb_audit.db`): yalnız cihazda, profil başına son 100
  deneme, `DenialCache` ile JVM'de test edilen kırpma kuralı.
- `:app/ParentScreen` — "Reddedilen denemeler" kartı: zaman, gerekçe etiketi, video
  başlığı (geçmişten çözülür), kanal; tek düğmeyle temizleme + onay diyaloğu.
- Doğrulama kolaylığı: `dump`'a `audit` bloğu; iki yeni debug op'u (`denial-probe`,
  `denial-clear`) — ikisi de **izin vermiyor**, yalnız reddi tetikliyor/siliyor.

## Sayısal kanıt (tap değil, dump)

| Dosya | Ne gösteriyor |
|---|---|
`dump-denial-probe-1.json` | `audit.count=1`; satır: `WbM7GP7QoEM`, gerekçe `CHANNEL_NOT_ALLOWED`, etiket `kanal izinli değil`, kanal `UCHnyfMqiRRG1u-2MsSQLbXA` (extractor'ın çözdüğü gerçek kanal), başlık `Are Rogue Waves Real?` (geçmişten). Reddedilen video **allowlist'te olmayan** bir kanaldan (Veritasium): gerçek bir deneme. |
`dump-temizleme-once.json` | Temizlemeden **önce**: `audit.count=1`, `usage.total=23`, `watch.rows=3`, `playlists.count=1` |
`dump-temizleme-sonra.json` | `denial-clear=1` sonrası: `audit.count=0`, `usage.total=23` (aynı), `watch.rows=3` (aynı), `playlists.count=1` (aynı) — **temizleme bütçeye/geçmişe/listelere dokunmuyor** |
`dump-force-stop-sonrasi.json` | `am force-stop` sonrası süreç yeniden doğduğunda kayıt **diskten** geldi: `audit.count=1`, aynı satır |

## Ekran görüntüleri (4)

| Dosya | Ekran |
|---|---|
`00-acilis-profil-secimi.png` | Açılış profili seçimi ("Kim izliyor?") — iki profil var (ADR-0006) |
`01-veli-denetim-kaydi.png` | **"Reddedilen denemeler" kartı**: `1 deneme · son 100 tanesi tutuluyor`, `12:02 · Are Rogue Waves Real? / UCHnyfMqiRRG1u-2MsSQLbXA · kanal izinli değil`, "Denetim kaydını temizle". Üstünde "kanal bilinmeyen: 20 dk (feed'de gezinme)" satırı ("Bugün" bölümünün kanalsız süresi) |
`02-denetim-temizleme-onayi.png` | Onay diyaloğu: *"Deniz profilinin 1 reddedilen deneme kaydı silinir. İzleme geçmişi, süre ve bütçe değişmez."* |
`03-denetim-temizlendi.png` | Temizleme sonrası: `Kayıt yok · son 100 tanesi tutuluyor`, *"1 deneme silindi."* geri bildirimi, "Geçmiş: Deniz: 1 kayıt" **duruyor** |

Cihaz nezaketi: 1 `am start`, 4 ekran görüntüsü, sonunda `am force-stop dev.eytb`.
Ebeveyn ekranı PIN ile açıldı (`246810` — ticket 24 oturumunun bıraktığı PIN, **değiştirilmedi**).

## Yan etkiler (cihazda kaldı)

- Denetim kaydında **1 satır** bırakıldı (`WbM7GP7QoEM`, "Are Rogue Waves Real?",
  `CHANNEL_NOT_ALLOWED`) — kalıcılık testi bunu üretti ve silinmedi; veli ekranı açıldığında
  gerçek bir kayıt görünür. İstenirse "Denetim kaydını temizle" ile silinir.
- Bütçe/geçmiş/listeler/allowlist **değişmedi** (yukarıdaki dump'lar).
