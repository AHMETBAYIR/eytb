# Ticket 16 — Oynatıcı ekstraları: altyazı + ekran açık

Tarih: 2026-12-13 · Cihaz: PJZ110 (`localhost:5555`) · APK: `app/build/outputs/apk/debug/app-debug.apk`

## Neden bu ticket'ta iş yapıldı (ticket metni "30'a devredildi" diyor)

Ticket 16'nın notu "iş yapma, 30'un kapsadığını doğrula" diyor. Doğrulama şunu gösterdi:
**ticket 30 menüyü getirdi, altyazıya giden veri yolunu getirmedi.** 30'un kendi devir notu
bunu açıkça yazıyor (`docs/handoff/30-wiring.md`):

> "Altyazı listesi boş. `VideoStreams` altyazı izi taşımıyor; sayfa 'Kapalı' satırı ve
> 'Bu videoda altyazı yok' notuyla açılıyor."

Yani 30 kapsadı: `Açıklamalı Altyazılar` sayfası + `Kapalı` satırı + seçici satır mantığı
(Flow `PlayerSettingsPages.kt:178-245` kopyası). Kapsamadı: (a) extractor'ın altyazılarının
`VideoStreams`'e taşınması, (b) `:playback`'te yan metin kaynağı kurulması, (c) seçimin
`MediaController`'a uygulanması, (d) "varsayılan açık" tercihi. Bunlar olmadan menü **kalıcı
olarak boş** kalıyordu — yani 30 kapsamadı, boşluğu bıraktı. Eksik kısım burada tamamlandı;
hız (D7, 0,5×–2×, `MediaPlaybackSpeedLevels.kt`) **zaten vardı ve dokunulmadı**.

## Ne yapıldı

| Katman | Dosya | Ne |
|---|---|---|
DTO | `:gate/ContentSource.kt` | `SubtitleTrack` (id, imzalı url, mime, dil, etiket, otomatik) + `VideoStreams.subtitles` (varsayılan `emptyList()`). Mime beyaz listesi kapının sözleşmesi (`SUPPORTED_MIME_TYPES`) |
Eşleme | `:data-extractor/Subtitles.kt` (yeni) | `SubtitlesStream` → DTO: TTML/VTT geçer, SRT/TRANSCRIPT düşer; **benzersiz kimlik** (`dil\|etiket\|auto`), etiket yedeği, adressiz/dilsiz parça düşer. Asla patlamaz |
Kaynak | `:data-extractor/NewPipeContentSource.kt` | `streams()` → `subtitles = Subtitles.of(info.subtitles)` |
Oynatma | `:playback/SubtitleSources.kt` (yeni) | `SingleSampleMediaSource` + `setTreatLoadErrorsAsEndOfStream(true)` + 429/5xx geri çekilme; `MergingMediaSource(true, true, video+audio, *subtitles)` |
Oynatma | `:playback/StreamSources.kt` | Altyazı **her iki** yolda (DASH ve progressive) birleşime eklenir; kurulamazsa altyazısız devam |
Oynatma | `:playback/PlaybackService.kt` | `kaynak hazır: … subtitles=N` log satırı (outcome tel formatı değişmedi) |
Tercih | `app/ParentStore.kt` | `subtitle_default_on`, **global** anahtar (ticket 16 · D9). `dynamic_color` ile aynı kapta; `PROFILE_KEYS`'e girmez (D9 açıkça "profil başına DEĞİL" diyor) |
Kablolama | `app/AppContainer.kt` | `subtitleDefaultOn()` / `saveSubtitleDefaultOn()` + `bump()` |
Ayar | `app/ParentScreen.kt` | "Görünüm" kartında **"Altyazılar varsayılan açık"** anahtarı (dinamik renk satırının birebir deseni) |
Seçim | `app/PlayerSubtitleChoice.kt` (yeni) | Flow `bestMatch`/`baseLanguage` kopyası: tam etiket > temel dil (`tr-TR`↔`tr`) > yazılı parça > otomatik. Uyan dil yoksa **`null`** |
Oynatıcı | `app/EytbPlayerScreen.kt` | (a) `PlayerSessionSubtitles` (oturum kararı: video değişince korunur, süreç ölünce sıfırlanır); (b) varsayılan karar **her medya öğesi için bir kez** uygulanır (kuyrukta `videoId` değişmez → medya kimliği anahtar); (c) seçim `TrackSelectionOverride(group, index)` ile — kimlikle değil, çünkü `MergingMediaPeriod` id'lere `i:` öneki ekliyor; (d) CC hapı açık istekte cihaz dilini, uymazsa ilk parçayı seçer — **varsayılan açık** bu yolu kullanmaz (rastgele dil açmaz); (e) `KeepScreenOnImmersive(keepScreenOn = isPlaying \| buffering)` |
Debug | `app/src/debug/…/DebugBridge.kt` | `dump` → `"subtitles":{"defaultOn":…}`; yeni op `subtitles --es value on\|off` (tercih bir görünüm bayrağı; izin vermez) |
Kanıt | `canary/CanaryCheck.kt` | Altyazı adımı: yapısal iddialar (kimlik benzersiz, mime beyaz listede, https) + **gerçek gövde probe'u** (`200`, `<tt`, `cues=N`). Liste boşsa `subtitles=none` yazar, patlamaz. Ayrıca canary'nin `PolicyEngine` çağrısı ticket 23 sonrası imzaya uyarlandı (canary derlenmiyordu) |
Atıf | `docs/ATTRIBUTION.md` | Ticket 16 tablosu: 3 kaynak satırı + kopyalanmayanlar |
Tasarım | `docs/design/v1-screens.md` | "kalite/altyazı v1'de menüde yok" cümlesi artık yanlıştı (ticket 30 menüyü getirdi, 16 veri yolunu bağladı) — düzeltildi; `Yapılmayacaklar` satırı güncel hâle getirildi |

## Testler

| Modül | Ne | Sonuç |
|---|---|---|
`:data-extractor` | `SubtitlesTest` (6): iki `en` parçası **farklı** id · TTML/VTT geçer, SRT/TRANSCRIPT düşer · otomatik işaretlenir · adsız parça etiketsiz kalmaz · adressiz parça düşer · boş liste | 6/6 ✅ |
`:gate` | `GatedContentSourceTest` (14, 3'ü yeni): varsayılan akışta altyazı yok · **reddedilen videonun altyazısı da verilmez** · izinli videonun altyazısı geçer | 14/14 ✅ |
`:app` | `PlayerSubtitleChoiceTest` (6): `tr-TR`→`tr` eşleşir · tam etiket temel dile tercih · yazılı > otomatik · **uyan dil yoksa hiçbiri** · boş tercih seçmez · etiketsiz parça eşleşmez | 6/6 ✅ |
Diğer | `:policy :auth :data-index :index-room :download :playback :lists` | yeşil ✅ (bütçe/kapı davranışı değişmedi) |
Canary | `./gradlew :canary:run` — gerçek YouTube | **PASS** |

```
subtitles=2 first=en/application/ttml+xml body=1204B cues=6 … denied=CHANNEL_NOT_ALLOWED
```

Ölçüm: canary'nin toplam istek sayısı `requests=14` (6 extraction + probe'lar + 2 altyazı
gövdesi). Bu videoda 2 parça × ~1,2 KB — veri maliyeti ihmal edilebilir, yani brief §6.3'ün
"100 KB'ı aşarsa yalnız seçili parçayı kat" önlemi **gerekmedi**.

## Cihaz kanıtı

`am start` **2** · ekran görüntüsü **0** · iş sonunda `am force-stop` (doğrulandı: `ps -A | grep -c eytb` = 0) ·
`subtitles.defaultOn` cihazda açıldı, **sonra false'a geri alındı** (cihaz bulunduğu gibi bırakıldı).

Sayısal (dump + logcat):

```
EytbPlayback: kaynak hazır: video=jNQXAC9IVRw path=DASH_MERGED itag video=134 ses=140
              res=320x240 codec=avc1.4D400C subtitles=2          <- iki kez, iki oynatmada
EytbPlayback: isPlaying=true channel=UC4QobU6STFB0P71PMvOGN5A      <- 19 sn sonuna kadar oynadı, çökme yok
dump (op subtitles on)  -> "subtitles":{"defaultOn":true}
dump (op subtitles off) -> "subtitles":{"defaultOn":false}
```

Dosyalar: `reports/ticket-16/dump-subtitles-default-on.json`, `…-restored.json`

Log satırı yukarıdaki biçimde iki kez görüldü (11:13:24 ve 11:24:10); logcat halkası
uiautomator çıktısıyla döndüğü için dosyaya alınamadı, bu yüzden burada metin olarak duruyor.

Cihazda görülen ama yakalanamayan: `Açıklamalı Altyazılar → Altyazılar` satırı **"Kapalı"**
gösterdi — cihaz dili `tr-TR`, videoda yalnız `en` parçalar var, `subtitle_default_on=true`
olmasına rağmen altyazı **açılmadı**. Bu, ticket'ın istediği davranışın ta kendisi
("rastgele dil açılmaz"). Oynatma sırasında ayarlar sayfası açıldığında bu satır doğru
değeri gösterdi; oynatma bitip period bırakılınca liste boşaldı ve sayfa dürüstçe
"Bu videoda altyazı yok." yazdı (türetilmiş durum — uydurma yok).

## Ekran görüntüsü neden yok

Telefon **sahibi tarafından aktif kullanılıyordu**: deneme sırasında önplandaki uygulama iki kez
değişti (`jp.nonbili.nora`, sonra `com.termux`), yani dokunuşlarım kullanıcının ekranına
gidecekti. Cihaz nezaketi kuralı gereği etkileşim **kesildi**; elimdeki 2 açılış hakkı
kullanıldı, 4 ekran görüntüsü hakkı **kullanılmadı**. Kalan görsel adım (altyazı metninin
ekranda görünmesi) aşağıdaki tek açık uç olarak bırakıldı.

## Kopyalama (ADR-0005)

Baktığım istemciler: **Flow** (`player/media/MediaLoader.kt:468-576`,
`player/stream/CaptionTrackResolver.kt:153-183`), **LibreTube**
(`NewPipeMediaServiceRepository.kt:350-357`, `OnlinePlayerService.kt:346-356`),
**NewPipe** (extractor'ın `SubtitlesStream` sözleşmesi).

- **Kopyaladım**: Flow'un yan metin birleştirmesi (`SingleSampleMediaSource` + `MergingMediaSource`,
  `setTreatLoadErrorsAsEndOfStream(true)`, 429 geri çekilmesi) → `:playback/SubtitleSources.kt`;
  Flow'un dil eşleştirmesi (`bestMatch`, `baseLanguage`) → `app/PlayerSubtitleChoice.kt`.
- **Kalıbı aldım, kodu almadım**: LibreTube'un `SubtitleConfiguration` alan seçimi (rol bayrağı,
  dil, mime) ve extractor→DTO eşlemesi; iki modeli yan yana yaşatmamak için bizim DTO'ya yazıldı.
- **Uymuyor, kopyalanmadı**: Flow `resolveTracklist`/`ResolvedCaption`/`CaptionFormat` (InnerTube
  yanıtını doğrudan okuyor; bizde yanıt extractor'da), `timedTextUrl()` (fmt'i extractor kuruyor),
  `Srv3SubtitleParser` + decoder fabrikası (yalnız srv3 için; Media3'ün `TtmlParser`'ı var),
  `SubtitleTimingCard`/`SubtitleCustomizer`/`LocalSubtitleFiles`/`SubtitleSelection` (gecikme,
  stil, yerel dosya, URL ile seçim — bizde URL denetleyiciye hiç gitmiyor).
- **Sıfırdan**: `:gate.SubtitleTrack`, `Subtitles.kt` (mime beyaz listesi + benzersiz kimlik),
  `subtitle_default_on`, `Tracks` → seçim eşlemesi. Bunların hiçbir istemcide karşılığı yok
  (hiçbiri kapı DTO'su taşımıyor).
- Filtre: hiçbiri izin verilmeyen videoya **yeni yol açmıyor** — hepsi kapıdan geçmiş **tek bir
  videonun içindeki** parça seçimi. Altyazı adresi `:app`'e ulaşmıyor; seçici yalnız
  `currentTracks`'ten dil/etiket okuyor.

## Kapatılmayan tek şey

**Altyazı metninin ekranda görünmesi cihazda gözle doğrulanamadı.** Sebep: telefon sahibi
tarafından kullanılıyordu (yukarıda). Riski küçülten kanıtlar: gerçek YouTube TTML gövdesi
canary'de indirildi (`200`, `<tt` kökü, **6 cue**) ve Media3 1.11.1 `application/ttml+xml`'i
`DefaultSubtitleParserFactory` ile tanıyor. Riski büyüten kanıt: YouTube TTML'inin Media3
ayrıştırıcısıyla **cihazda** eşleştiği görülmedi. Bozulursa tek satırlık plan B hazır
(`Subtitles.kt` içinde `fmt=ttml` → `fmt=vtt`, mime `text/vtt`); uygulanmadı çünkü ölçüm yok.

İkinci küçük not (bu ticket'ın işi değil): ticket'ın "indirilen videoda altyazı yok, indirme
sayfasında yazılır" maddesi **ticket 27**'nin kabul listesinde duruyor; indirme arayüzü henüz
yok (indirme hattı yalnız debug APK'sında), o yüzden not yazılacak bir sayfa da yok.
