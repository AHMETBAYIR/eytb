# Ticket 14 — kalan süre rozeti ve duruş/kilit ekranı: cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug). Tarih: 2026-12-13.

Ticket'ın "Kısmen yapıldı" notu şunu diyordu: *"Eksik: duruş/kilit ekranının görsel
doğrulaması — ekran görüntüsü hiç alınamadı."* Bu dosya o boşluğu kapatıyor. Rozet ve
"bütçe dolunca oynatma durur" tarafı zaten çalışıyordu; burada yeniden yazılmadı, yalnız
görsel + sayısal kanıtı alındı.

## Ne kanıtlandı

| İddia | Kanıt |
|---|---|
Kilit ekranı **tek cümle + tek düğme**, azarlamayan ton (kırmızı/ikon/ses yok) | `01-kilit-butce.png`: kart, tek cümle ("Bugünlük süre bitti. Yarın 07:00'de yine izleyebilirsin."), tek düğme ("Ebeveyn modu"). Etiket, ikon, ünlem yok |
Bütçe 0 → kilit **çıkıyor** | `01-dump-kilit-butce.json` → `session.lockReason=BUDGET_EXHAUSTED`, `usage.budget=0`, `usage.remaining=0` (rozet ile aynı an) |
Ekrandaki cümle ile kapının cümlesi **aynı kaynaktan** | dump'taki `config.channels[].refusal` = ekran görüntüsündeki metin, karakter karakter aynı (`refusalText`) |
Program penceresi dışında **aynı kilit, farklı cümle** | `02-kilit-pencere.png` + `02-dump-kilit-pencere.json` → `lockReason=OUTSIDE_SCHEDULE`, cümle "Şimdi izleme saati değil. Saat 03:00'de açılır." |
Geri tuşu kilidi **açmıyor** | Ekran kilidindeyken `input keyevent 4` → `ResumedActivity` **launcher** oldu (uygulama kapandı, feed açılmadı), süreç ayakta ve `05-dump-geri-sonrasi.json` hâlâ `BUDGET_EXHAUSTED` + `budget=0`. Sonra yeniden açılış + profil seçimi → kilit **aynı cümleyle** geri geldi |
Süre geri verilince kilit **kalkıyor** | `04-dump-kilit-kalkti.json` → `lockReason="-"`, `remaining=47`; `03-rozet-kilit-kalkti.png`: feed geri geldi, üst barda **"48 dk"** rozeti, beş sekme görünür |
Kalan süre rozeti **saniye saniye yanıp sönmüyor** | Rozet metni tam dakika (`EytbBudgetChip` → `"$remainingMinutes dk"`); oynatıcıda değer 10 sn'de bir okunuyor (`EytbPlayerScreen.kt:347-353`) ama tam sayı olduğu için yazı en fazla dakikada bir değişir. Feed'de ekran görüntüsü: "48 dk" / dump: `remaining=47..48` |
Kilit yalnız **çocuk** duraklarını kapatıyor | Kod: `EytbRoot` → `if (lock != null && screen.isChild)`; `Ebeveyn modu` düğmesi kapıya (PIN) gider. Süre uzatmanın tek yolu bu — Flow'un "tek dokunuşla +15 dk"sı bizde **yok** |

**Rozet metni hakkında:** ticket maddesi `"21 dk kaldı"` yazıyor, ekranda `48 dk` yazıyor.
Bu bilinçli: `docs/design/v1-screens.md` §"Seçilen üslup: D — Flow" rozetin metnini `11 dk`
olarak sabitliyor (oynatıcıda scrub'ın sağında dar bir hap) ve ticket'ın "Kısmen yapıldı"
notu da `'78 dk'` hâlini zaten kabul etmiş. Uzun biçim (`21 dk kaldı`) eklenirse iki ekranın
aynı sayıya iki farklı cümle söylemesi riski doğar; tek kaynak `EytbBudgetChip`.

## Bu oturumda kod tarafında değişen (görsel doğrulama bunları gerektirdi)

1. **`LockScreen` etiketi kaldırıldı** (`EytbRoot.kt`). Kartta "mola" yazan bir etiket
   vardı; ticket maddesi "tek cümle + tek düğme", tasarım §4 tablosu da etiket saymıyor.
   Ekranda artık yalnız cümle + düğme var. KDoc'a geri tuşu davranışı yazıldı
   (kilit **politika durumu**, ekran bayrağı değil — bu yüzden geri tuşu onu açamaz).
2. **`:app` JVM testi** (`app/src/test/kotlin/dev/eytb/DenyTextsTest.kt`, 8 test) +
   `app/build.gradle.kts`'e JUnit 5 düzeni (`:index-room` ile aynı). Kilitlenen iddialar:
   her `DenyReason` boş olmayan **tek** cümleye eşlenir, gerekçeler birbirine karışmaz
   (bilinçli istisna: `NO_BUDGET`/`NO_SCHEDULE` tek cümle), ret **ağ/kaynak hatası dili
   taşımaz** ("ağ", "internet", "bağlantı", "http", "403", "codec", "manifest", "hata",
   "yasak", "ceza" kelimeleri yasak), süre retti pencere açılışını yazar.
   Çalıştırma: `./gradlew :app:testDebugUnitTest`.

## Kopyalama kuralı (ADR-0005)

Baktığım istemciler: Flow `app/src/main/java/io/github/aedev/flow/ui/screens/settings/wellbeing/TimesUpScreen.kt`
(+ `notification/DailyLimitGuard.kt`), LibreTube, NewPipe → **kopyalamadım**, çünkü Flow'un
ekranının gövdesi tam da bizde yasak olan şeyi taşıyor: **kimlik doğrulamasız
"İzlemeye devam et"** (`OutlinedButton` → `viewModel.keepWatching` → `guard.extend()`,
yalnız bir bekleme süresi var, PIN yok) — bu, günlük bütçeyi tek dokunuşla açar ve
çocuğun kendi süresini uzatmasına izin verir. Kalanı (ortalanmış kart + tek metin +
düğme, ~20 satır Compose) zaten bizde var; kopyalanacak bir görsel katman kalmıyor,
üstelik ikon (`HourglassBottom`) tasarım §4 tarafından açıkça yasak.
LibreTube ve NewPipe'ta günlük sınır / "time's up" ekranı **hiç yok**
(`grep -ri "dailylimit|times_up|timelimit"` → 0 sonuç), yani kopyalanacak karşılık yok.

`docs/ATTRIBUTION.md` **değişmedi**: bu ticket yeni kod kopyası içermiyor.

## Cihaz nezaketi — dürüst muhasebe

- `am start` **4 kez** çağrıldı, ama **2'si gerçek açılış** (1. açılış + geri tuşundan
  sonraki yeniden açılış); ikisi `Warning: Activity not started, its current task has been
  brought to the front` döndü, yani yeni etkinlik/görev doğmadı.
- Ekran görüntüsü **4** (cap 4). **Biri boşa gitti**: `01` olarak alınan kare, aynı cihazda
  eşzamanlı çalışan **başka bir oturumun** öne getirdiği Flow uygulamasını yakaladı
  (`io.github.aedev.flow`); silindi, yeniden alındı. Kanıt görüntülerinin ikisinde de o
  oturumun PiP videosu ve bildirimi görünüyor — bizim arayüzümüz değil.
- Sayısal doğrulama tap'le değil `dump` ile yapıldı; dokunuş yalnız profil seçimi için
  (2 tap: `540,547`).
- Bitince `am force-stop dev.eytb`.

## Debug köprüsü notu (bir sonraki oturuma)

`op budget` bugün `container.store.saveBudget(...)` çağırıyor, `AppContainer.saveBudget`
değil: yani `revision` artmıyor ve süpervizör dürtülmüyor. Sonuç, **uygulama önplanda
değilken** alınan bir `dump`'ın **bayat** kilit gerekçesi göstermesi
(`07-dump-bayat-neden-ornek.json`: bütçe 60 yazıldıktan sonra bile `BUDGET_EXHAUSTED`).
Kullanıcıya görünen bir hata değil — döngü yalnız önplandayken döner ve önplana dönüşte
`onVisibilityChanged → poke()` gerekçeyi aynı saniye tazeler (kanıt: `04-dump`). Yine de
op'un uygulamanın tek yazma yolundan geçmesi daha doğru olurdu; bu ticket'ta köprüye
dokunulmadı (yeniden kurulum + fazladan açılış gerektirirdi), not olarak bırakıldı.

## Kapı (bitiş kontrolü)

```
./gradlew :app:assembleDebug :app:testDebugUnitTest :policy:test :gate:test :auth:test \
  :data-index:test :data-extractor:test :index-room:testDebugUnitTest \
  :download:testDebugUnitTest :playback:test :lists:test
→ BUILD SUCCESSFUL — 615 JVM testi, 0 hata (8'i bu ticket'ın :app testleri)
```

## Cihazda bırakılan hâl

- Profil: **Deniz** (aktif), bütçe **60 dk**, kalan **47 dk**, pencere **07:00–22:00**,
  tavan yok, allowlist **2 kanal** (değiştirilmedi).
- Kilit yok (`lockReason="-"`), kanıt için geçici olarak `0` yapılan bütçe geri yazıldı,
  pencere `03:00–03:01`'den geri alındı.
- Süreç `am force-stop dev.eytb` ile durduruldu (`06-dump-son.json` son hâl).
