# 30 — Oynatıcı kopyası: bağlama (wiring) notu

Bu not, `EytbRoot.kt`'nin ana checkout'ta **eşzamanlı** düzenlendiği bilinciyle yazıldı.
Amaç: ticket 30'un çıktısını ana checkout'a alırken çakışacak satır sayısı **sıfır** olsun.

## Özet: `EytbRoot.kt` değişikliği **gerekmiyor**

Oynatıcı ekranının imzası bilinçli olarak korundu:

```kotlin
// app/src/main/kotlin/dev/eytb/EytbRoot.kt — DEĞİŞMEDİ
is Screen.Player -> EytbPlayerScreen(
    container = container,
    videoId = current.videoId,
    title = current.title,
    onBack = { setScreen(Screen.Child) },
)
```

`EytbPlayerScreen(container, videoId, title, onBack)` aynı parametreleri alıyor; değişen şey
gövdesi (elle yazılmış ekran → Flow kopyası). Yani **yama yok, sadece dosya değişimi**:

| Dosya | İşlem |
|---|---|
| `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt` | **değiştirildi** (gövde yeniden yazıldı: Flow kopyası) |
| `app/src/main/kotlin/dev/eytb/ui/flow/…` (26 dosya) | **yeni** (kopya) |
| `tools/copyflow.sh` | **yeni** (kopyalama yardımcısı) |
| `docs/ATTRIBUTION.md` | **değiştirildi** (ticket 30 tablosu) |
| `gate/src/main/kotlin/dev/eytb/gate/ContentSource.kt` | **değiştirildi** — **bu ticket'ın işi değil**, aşağıya bakın |

### `EytbRoot.kt` bu worktree'de neden elle düzenlenmedi

Worktree `bfbe314` üzerinde duruyor ve ana checkout'ta `EytbRoot.kt` **commit edilmemiş**
değişikliklerle dolu (ticket 12/19). Aynı dosyaya dokunmak, dosyayı iki farklı taban üzerinde
iki kez değiştirmek olurdu. İmza korunduğu için buna gerek de kalmadı.

## Yeni `AppContainer` yüzeyi: **yok**

Oynatıcı yalnızca zaten var olan üç şeyi okuyor:

| Üye | Ne için | Durum |
|---|---|---|
| `container.usageToday().remaining` | alt bardaki **kalan bütçe rozeti** (`78 dk`) | var |
| `container.window()` | ret kartındaki tek cümle (`refusalText`) | var |
| `Playback.connect/prepare` (nesne) | içerik yolu; URL ekranda hiç yok | var |

`AppContainer`'a eklenecek alan yok. `PlaybackRuntime`/`PlaybackService` tarafı da değişmedi.

## Uygulama sırası (ana checkout)

1. `app/src/main/kotlin/dev/eytb/ui/flow/…` altındaki 26 yeni dosyayı kopyala.
2. `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt`'yi bu worktree'deki sürümle değiştir.
   **Dikkat:** bu dosya ana checkout'ta commit edilmemiş değilse doğrudan değiştirilebilir;
   değiştirilmişse `git diff bfbe314 -- app/…/EytbPlayerScreen.kt` çakışma gösterir — o zaman
   worktree sürümü esas alınmalı (ticket 30 o dosyanın sahibi).
3. `docs/ATTRIBUTION.md` tablosunu ekle.
4. `./gradlew :app:assembleDebug :policy:test :gate:test`

## Ön koşul: `:gate/ContentSource.kt` içindeki `uploadedAt` (bu ticket'ın işi değil)

`bfbe314` **kendi başına derlenmiyordu**: `data-extractor/…/NewPipeContentSource.kt:209`
`VideoSummary(uploadedAt = …)` çağırıyor, ama `:gate`'teki `VideoSummary`'de o alan yok
(ana checkout'ta ticket 12'nin commit edilmemiş diff'i). Bu worktree'de derleme yapılabilmesi
için alan **aynı imzayla** eklendi:

```kotlin
val uploadedAt: java.time.Instant? = null,
```

Ana checkout'ta ticket 12 zaten bu alanı ekliyorsa bu satır **çakışmaz**, atlanır.

## Kopyalanmayan dosyalar (bilinçli)

| Flow dosyası | Neden |
|---|---|
`ui/components/videoplayer/VideoPlayerSurface.kt` | Flow'un `EnhancedPlayerManager` singleton'ına, `SurfaceView` el değiştirmesine, PiP'ye, ambient karelere, 360° küreye ve storyboard'lara bağlı. Bizim değişmezimiz tam tersi: `:app` bir `MediaController` görür, `PlayerView` eşlemesi 12 satırlık bir bloktur (ve ekranın içinde duruyor). |
`ui/components/videoplayer/DraggablePlayerLayout.kt` + `motion/*` (mini player) | Mini player, köşeye yapışma, küçültme/büyütme morph'u ve navigasyon yığını (`MiniPlayerActions`) gerektirir; ürünümüzde mini player yok. Jestlerin **içeriği** (parlaklık/ses/sar) `gesture/PlayerDragGestures.kt` ile geldi. |
`ui/components/videoplayer/controls/PlayerSeekbarRow.kt` + `SeekPreview*`/`SeekHeatmap*` | Bölüm, SponsorBlock segmenti, yorum işareti, storyboard ve ısı haritası çiziyor; extractor bunların hiçbirini vermiyor. Yerine Flow'un kendi `MediaSeekBar`'ı (zaten kopyalanmıştı) kullanılıyor. |
`ui/components/videoplayer/settings/SubtitleTimingCard.kt` | Altyazı kaynağımız yok (`VideoStreams` altyazı taşımıyor); düğme ölü olurdu. |
`ui/screens/player/PlaybackSpeedChoice.kt` | `PlayerPreferences` + kanal başına hız yazımı. Bizde kalıcı hız tercihi yok; oturum belleği (`PlayerSessionSpeed`) ve `PlaybackSpeedPolicy` kullanılıyor. |

## Bu ticket'ta **söylenmesi gereken** iki veri boşluğu

1. **Kalite menüsü tek satır.** Flow'un `QualityOption` listesi extractor'ın format listesinden
   geliyor; bizde `VideoStreams` **tek** video izi taşıyor (`:data-extractor` "sınırlı en iyi
   kodek" seçiyor) ve `:app` format listesini **görmüyor** (ADR-0001 gereği yalnız
   `MediaController` var). Menü kopya, listesi oynatıcının bildirdiği tek çözünürlük; seçim
   yapılamıyorsa bunu sayfa açıkça yazıyor ("Bu video tek kalitede geliyor").
2. **Altyazı listesi boş.** `VideoStreams` altyazı izi taşımıyor; sayfa "Kapalı" satırı ve
   "Bu videoda altyazı yok" notuyla açılıyor. `availableSubtitles` Media3'ün `Tracks`'inden
   türetiliyor, yani extractor yarın altyazı verirse menü **kendiliğinden** dolar.
