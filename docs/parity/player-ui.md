# Oynatıcı arayüzü (kopyalanmış) — parity denetimi

Kapsam: `app/src/main/kotlin/dev/eytb/ui/flow/ui/components/videoplayer/**` (18 dosya, 2 286 satır)
karşısında `references/flow/app/src/main/java/io/github/aedev/flow/ui/components/videoplayer/**`
(135 dosya) ve oynatıcının gövdesi `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt`.

Yöntem: her dosya upstream karşılığıyla `diff -u` ile satır satır karşılaştırıldı; davranış farkı
olan yerlerde **iki tarafın da** satırı aşağıda. Kopya ile birebir aynı olan dosyalar
(`PlayerEdgeScrim`, `PlayerInsets/EasedInsets`, `PlayerIconButton`, `GestureLevelSteps`,
`PlayerDragClaim`, `PlayerDragDetector`, `PlayerGestureThresholds`, `PlayerQualitySummary`)
"Kapsam" bölümünde listelendi; onlarda bulgu yok.

> **Satır numaraları 14:29 itibarıyladır.** `EytbPlayerScreen.kt` (ve
> `settings/PlayerSettingsMainPage.kt`, `settings/PlayerSettingsState.kt`) denetim sırasında
> başka bir ajan tarafından **değiştirildi** (mtime 14:22). O yüzden çağıran tarafta satırın yanına
> sembol adı da yazıldı; kopya dosyalar (`controls/`, `gesture/`, `motion/`) denetim boyunca sabitti.

---

## Bulgular

### 1. Bitmiş videoda "tekrar oynat" düğmesi boş; `hasEnded` oynatıcının gerçek durumundan türetilmiyor · ORTA
- biz: `app/src/main/kotlin/dev/eytb/EytbPlayerScreen.kt:849` (`PlayerTransportControls(...)` çağrısı) — `hasEnded = !isPlaying && durationMs > 0L && positionMs >= durationMs - 1_000L`; aynı dosyada `:651-654` `onPlayPause = { if (player.isPlaying) pause() else play() }`.
- upstream: `references/flow/.../player/EnhancedPlayerManager.kt:1064` — `hasEnded = playbackState == Player.STATE_ENDED && …`; `references/flow/.../ui/screens/player/stage/VideoStageControls.kt:158-169` — `if (playerState.hasEnded) { EnhancedPlayerManager.getInstance().replay() }`.
- fark: bizde `hasEnded` bir tahmin (konum sondan 1 sn içinde) ve `onPlayPause` bitişte `play()` çağırıyor; Media3'te `play()` yalnız `setPlayWhenReady(true)` demek (`media3-common` `Player.java:2595-2602`) ve iç motor `STATE_ENDED` iken iş üretmiyor (`ExoPlayerImplInternal.java:2495-2500`), yani konum son karede kalır — "Replay" ikonuna dokunmak hiçbir şey yapmaz; ayrıca son saniyede duraklatma yanlışlıkla "Replay" gösterir.
- öneri: `onPlayPause`'a `VideoStageControls.kt:158-169`'daki dallanmayı kopyala ve `hasEnded`'ı `player.playbackState == Player.STATE_ENDED` üzerinden türet.

### 2. `try/finally` atıldı: yarıda kesilen sürükleme `scrubbing` bayrağını kalıcı bırakıyor · ORTA
- biz: `app/.../videoplayer/gesture/PlayerDragGestures.kt:268-323` — `detectPlayerDrags(...)` doğrudan çağrılıyor, `try`/`finally` yok.
- upstream: `references/flow/.../gesture/PlayerDragGestures.kt:583-597` — `} finally { … if (seekDragStarted) { currentOnSeekDragChange(false); currentOnSeekCancelArmed(false) } … }`, gerekçesi yorumda: "A system takeover … cancels this coroutine outright, so neither onDragEnd nor onDragCancel runs (#906)".
- fark: `onDragCancel` yalnız `drag()` `false` dönerse çağrılıyor (`gesture/PlayerDragDetector.kt:73`), coroutine iptalinde çağrılmıyor; o durumda `scrubbing` `true` kalıyor (`EytbPlayerScreen.kt:741-743`), 250 ms'lik konum yoklaması susuyor (`:311` `if (!scrubbing) positionMs = …`) ve kontroller hiç otomatik gizlenmiyor — süre/sarmal okuması donar.
- öneri: `finally` bloğunu kopyala (`PlayerDragGestures.kt:583-597`); bizde yalnız `seekDragStarted` dalı gerekli.

### 3. Parlaklık jesti ekran başına ilk seferde %0'dan tohumlanıyor · ORTA
- biz: `EytbPlayerScreen.kt:350` — `var brightnessLevel by remember { mutableFloatStateOf(0f) }`; `gesture/PlayerDragGestures.kt:125-128` — `val level = currentBrightnessLevel(); brightnessGestureLevel = if (level < 0f) AUTO_BRIGHTNESS_SEED else level`.
- upstream: `references/flow/.../ui/screens/player/state/PlayerScreenState.kt:71` — başlangıç `0.5f`; `.../effects/PlayerVolumeBrightnessEffects.kt:86-99` — `PlayerBrightnessRestoreEffect` hatırlanan seviyeyi yazar, "otomatik" `BRIGHTNESS_OVERRIDE_NONE` (-1) ile temsil edilir.
- fark: kopya jestin sözleşmesi "otomatik = negatif" ve "değer = pencere parlaklığı"; çağıran 0f verdiği için ilk dikey jest gerçek parlaklıktan değil %0'dan başlıyor — yukarı sürükleme siyahtan tırmanıyor, aşağı sürükleme `-0.05` eşiğini anında geçip otomatiğe dönüyor, yani "ilk aşağı sürükleme çalışmıyor".
- öneri: başlangıcı `-1f` yap ya da `window.attributes.screenBrightness`'ı oku; Flow'un geri yükleme mantığını kopyala (`PlayerVolumeBrightnessEffects.kt:86-99`).

### 4. `screenBrightness` hiç geri alınmıyor — oynatıcıdan çıkınca tüm uygulama o parlaklıkta kalıyor · ORTA
- biz: `.../gesture/PlayerDragGestures.kt:154-163` — yalnız `layoutParams.screenBrightness = newBrightness` yazılıyor; `app/src/main/kotlin` içinde `screenBrightness`'ın başka hiçbir yazımı/geri alımı yok (grep: tek eşleşme bu satır), ve uygulama tek Activity/tek pencere (`MainActivity.kt:37-59` `setContent`, ekran geçişi Compose'da `EytbRoot.kt:355`).
- upstream: `references/flow/.../ui/screens/player/effects/PlayerWindowEffects.kt:117-119` — tam ekrandan çıkışta `layoutParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE`; `.../MainActivity.kt:356-360` — `onStop`'ta aynı sıfırlama.
- fark: çocuk oynatıcıda ekranı kısıp geri döndüğünde ana ekran ve **veli PIN ekranı** da kısık kalır (süreç ölene kadar), çünkü parlaklık pencereye yazılıyor ve pencere tüm uygulama.
- öneri: oynatıcı ekranından çıkarken/`onDispose`'ta `BRIGHTNESS_OVERRIDE_NONE` yaz (kopya: `PlayerWindowEffects.kt:117-119`).

### 5. Yatay sürüklemenin tabanı yoklamadan (250 ms'e kadar eski) okunuyor · KUCUK
- biz: `.../gesture/PlayerDragGestures.kt:200-202` — `seekDragBaseMs = currentPositionProvider()`; sağlayıcı `EytbPlayerScreen.kt:311`'de 250 ms'de bir yazılan `positionMs`.
- upstream: `references/flow/.../gesture/PlayerDragGestures.kt:388-390` — `seekDragBaseMs = manager.getPlayer()?.currentPosition ?: currentPositionProvider()`.
- fark: sürükleme başladığında taban gerçek oynatma konumu değil, en son yoklama/yazma olabiliyor; ilk karede hedef geri/ileri sıçrayabiliyor (`positionMs` ayrıca kaydırıcı ve `seekBy` tarafından da yazılıyor).
- öneri: sağlayıcıyı `{ controller?.currentPosition ?: positionMs }` yap — `PlayerDragGestures.kt:390`'ın bizdeki karşılığı tek satır.

### 6. Tam ekran düğmesi yalan söylüyor: `isFullscreen` parametresine "doldur" bayrağı verilmiş · ORTA
- biz: `EytbPlayerScreen.kt:859` — `isFullscreen = zoomed`; `:670-674` (`onFullscreenClick`) — `zoomed = !zoomed` (`AspectRatioFrameLayout.RESIZE_MODE_ZOOM`); `.../controls/PlayerBottomBar.kt:175` — `icon = if (isFullscreen) FlowGlyphs.CloseFullscreen else FlowGlyphs.OpenInFull`, `:132` — `padding(top = if (isFullscreen) 4.dp else 0.dp)`; çağrı `EytbPlayerScreen.kt:670-674` (`onFullscreenClick`).
- upstream: `references/flow/.../stage/VideoStageControls.kt:177` — `onFullscreenClick = { screenState.toggleFullscreen() }`; yeniden boyutlandırma **ayrı** eylem: `:178-181` `onResizeClick` → `cycleResizeMode`, ikonu `VideoPlayerTopBar.kt:204-216` `resizeMode`'a göre; `.../controls/PlayerControlsOverlay.kt:359` — `isFullscreen = isFullscreen` (gerçek tam ekran).
- fark: kopyalanan parametrenin anlamı değiştirilmiş: doldur modu açıkken alt sağdaki düğme "tam ekrandan çık" ikonu gösteriyor, oysa ekran tam ekrandan hiç çıkmıyor ve dokunuş yalnız kırpma/doldurma değiştiriyor.
- öneri: düğmeyi bir "doldur/kırp" eylemi olarak adlandır (upstream'in resize düğmesi, `VideoPlayerTopBar.kt:204-216`) ya da `isFullscreen`'i `true` sabitleyip ikonu sabitle.

### 7. Oynat/duraklat ve ±10 sn düğmeleri erişilebilirlik etiketini kaybetti · ORTA
- biz: `.../controls/PlayerTransportControls.kt:117-131` — `Box(...).background(...).clickable(interactionSource, indication = null)` ve çocuğu `PlayerIcon(...)`; `:268-269` — `PlayerIcon` = `Canvas` (semantics yok); `:207-262` — `SkipSecondsButton` yalnız `Canvas` + `Text(seconds)`.
- upstream: `references/flow/.../controls/PlayerTransportControls.kt:163-179` — `Icon(imageVector = …, contentDescription = stringResource(R.string.player_replay|pause|play))` içinde `FilledIconButton` (`:128`), `:200-231` `SkipButton` `contentDescription` alıyor.
- fark: ikonlar Canvas'a çevrilirken `contentDescription` aktarılmadı ve `IconButton`'ın `Role.Button` semantiği kayboldu → TalkBack ana oynatma düğmesini adsız duyuruyor, ±10 sn düğmeleri yalnız "10" olarak okunuyor.
- öneri: tıklanabilir `Box`'a `Modifier.semantics { role = Role.Button; contentDescription = … }` ekle; metin kaynağı `PlayerTransportControls.kt:172-178`.

### 8. Çift dokunma bölgeleri kopyalanmadı: 3. dokunuş kaydırma değil, kontrol açıyor · ORTA
- biz: `EytbPlayerScreen.kt:761-773` — `detectTapGestures(onTap = … , onDoubleTap = …)`; `val third = size.width / 3f`; `offset.x < third -> seekBy(-SKIP_MS)`.
- upstream: `references/flow/.../gesture/DoubleTapSeekZones.kt:5-28` — `TapZone { EDGE, BACK, CENTER, FORWARD }`, `tapZoneOf(x, width, sideFraction, edgePx)` ve `DOUBLE_TAP_SEEK_WINDOW_MS = 800L` ("A tap on the same side inside it adds to that seek"); `PlayerGestureModifier.kt:57-59` bu bölge/kenar parametrelerini jeste geçiriyor.
- fark: bizde 800 ms içindeki **üçüncü** dokunuş `onTap` olarak kontrolleri açıp kapatıyor (Flow aynı yönde +10 sn daha ekliyor) ve yan kenar şeridi (sistem geri jestinin bölgesi) da -10 sn'ye düşüyor; `sideEdgeIgnorePx` yalnız sürüklemelere uygulanıyor (`PlayerDragGestures.kt:281-285`).
- öneri: `tapZoneOf` + birikim penceresini kopyala (`DoubleTapSeekZones.kt:1-28`, `PlayerGestureModifier.kt:57-59`).

### 9. Altyazı anahtarı "açık/kapalı" semantiğini ve kabını kaybetti — yalnız renk değişiyor · KUCUK
- biz: `.../controls/VideoPlayerTopBar.kt:161-170` — `TopBarIconButton(onClick = actions.onSubtitleClick, icon = FlowGlyphs.ClosedCaption, tint = if (isSubtitlesEnabled) primary else PlayerScrimContent)`.
- upstream: `references/flow/.../controls/VideoPlayerTopBar.kt:268-283` — `TopBarToggleIconButton(checked = isSubtitlesEnabled, onCheckedChange = …, icon = Rounded/Outlined.ClosedCaption, onLongClick = actions.onSubtitleLongClick)`; `TopBarToggleIconButton.kt:31-38` — "Over arbitrary video a tint shift is close to invisible against a bright frame, so checked state takes a container … instead of a colour alone"; `:42-58` `ToggleOn/ToggleOff` haptiği + `IconToggleButton` semantiği.
- fark: bizde durum yalnız bir renk tonuyla anlatılıyor (Flow'un kendi dokümanına göre parlak kare üzerinde görünmez), `checkable` semantiği yok ve uzun basma yolu (altyazı seçici) yok.
- öneri: `TopBarToggleIconButton`'ı kopyala (`references/.../controls/TopBarToggleIconButton.kt:42-108`); uzun basma istemiyorsak `onLongClick` null bırakılır.

### 10. Süre okuması sıfır dolgusunu kaybetti: `0:07` (hedef `00:07`) · KUCUK
- biz: `.../controls/PlayerTimePill.kt:70-87` — `formatPlayerTime(...)`; `app/src/main/kotlin/dev/eytb/EytbFormat.kt:28-31` → `:14-23` `formatDuration` (dolgu parametresi yok, `%d:%02d`).
- upstream: `references/flow/.../utils/FormatUtils.kt:17-30` — `padMinutes` parametresi ("which is what the on-video player controls render"); `.../controls/PlayerTimePill.kt:146-149, 152-156` — `formatDuration(..., padMinutes = true)`.
- fark: kopya dosyanın kendi başlığındaki hedef okuma `00:07 / 22:37` (`PlayerBottomBar.kt:38`), kod ise `0:07 / 22:37` üretiyor; dakika 9→10 geçerken hap bir karakter genişliyor.
- öneri: `formatPlayerTime`'a dolgu ekle — kaynak `FormatUtils.kt:24-29`'daki `padMinutes` dalı.

### 11. `MediaSeekBar`'ın KDoc'u artık yalan: playhead composition'da okunuyor · KUCUK
- biz: `app/.../ui/components/shared/MediaSeekBar.kt:90` — `val fraction = value().coerceIn(0f, 1f)` (composition okuması), buna karşın `:52-53` ve `:61` hâlâ "read out of one [SliderState] … so nothing recomposes between drags" diyor; çağıran `.../controls/PlayerBottomBar.kt:183-198` `value = { positionProvider() / duration }`, konum 250 ms'de bir yazılıyor.
- upstream: `references/flow/.../ui/components/shared/MediaSeekBar.kt:117-134` — `SliderState` + `snapshotFlow` + `isScrubbing`; okuma layout/draw fazında, composable geçersizleşmiyor.
- fark: bizde sarmalayıcı saniyede dört kez yeniden kompoze ediliyor ve geri kalan KDoc (kopyadan kalan) bunun tersini iddia ediyor; sürükleme sırasında gösterilen değer de `SliderState` yerine çağıranın `positionMs`'ine bağlı.
- öneri: ya `:52-53, 61` KDoc'unu gerçeğe göre düzelt, ya `SliderState`/`isScrubbing` bloğunu kopyala (`MediaSeekBar.kt:117-134`).

---

## Meşru sapmalar (bulgu değil)

ADR-0005 "dosyayı al, içini sil" ve AGENTS değişmezleri gereği bilinçli olan farklar:

1. **Canlı yayın** (`isLive`, `LiveEdgePolicy`, `LiveDot`, "yayının gerisindeyim" metni) — `PlayerTimePill.kt` ve `PlayerBottomBar.kt`'den çıkarıldı; başlıkta gerekçeli.
2. **Yorum düğmesi / bölüm çipi / SponsorBlock / ısı haritası / storyboard önizlemesi / fine-scrub** — `PlayerBottomBar.kt:37-56` ve `MediaSeekBar.kt:37-41` başlıklarında gerekçeli; extractor bu verileri vermiyor.
3. **`hidePills`, `edgeAligned`, `hangBelowVideo`, `isPortraitFullscreen`, `PlayerBottomBar`'ın `isScrubbing` parametresi** — ilgili Flow özellikleri (portrait fullscreen, kontroller gizliyken ince şerit) bizde yok; `isScrubbing`'ın MediaSeekBar içindeki karşılığı ayrı bulgu (bkz. §11).
4. **Dikey sürüklemenin her zaman sahiplenilmesi** (`onAxisAccepted VERTICAL -> true`, `PlayerDragGestures.kt:289-290`) — upstream `currentIsFullscreen` istiyordu çünkü dıştaki sheet'e dikey sürükleme bırakılıyordu; bizde sheet/mini-player yok, ekran zaten tam ekran.
5. **`brightnessSwipeGesturesEnabled` / `volumeSwipeGesturesEnabled` / `seekSwipeGesturesEnabled` / `allowVolumeBoost` / `speedSwipe*` parametrelerinin atılması** — bizim ayar ekranında böyle anahtarlar yok (`settings/` içinde `swipe` geçmiyor) ve ses tavanı (%100) bilinçli (çocuk uygulaması).
6. **Tam ekrandan çıkma / "daha çok video" sürüklemesi (`resistedTravel`, `VelocityTracker`, `scope`, spring geri oturma)** — mini player ve aşağı-sürükle-küçült yok; gerekçe `PlayerDragGestures.kt:20-45`.
7. **`onSeekCancelArmed` boş lambda** (`EytbPlayerScreen.kt:746` `{ }`) — sarmalama "iptal" görseli (`SeekDragOverlay`) kopyalanmadı; jestin iptal mantığı ve `Confirm` haptiği kopyada duruyor (`PlayerDragGestures.kt:213-231`). Görsel yok, davranış var.
8. **`PlayerSettingsSheet`/`Pages`/`MainPage` çıkarımları**: ekolayzır, altyazı stili, küresel sürükleme hızı, cast/PiP/uyku, autoplay, ambient/zoom, sponsorblock, not/kare kaydet — hepsi dosya başlarında tek tek listelenmiş. Bizim eklemeler: "Sessiz kısımları atla" satırı, ses parçası bölümünün `size > 1` ile gizlenmesi, tek kalite için "bu video tek kalitede geliyor" alt yazısı.
9. **`IconButtonDefaults.shapes()` yerine varsayılan şekil** (`PlayerIconButton.kt:29-31`, `VideoPlayerTopBar.kt:188-207`) — material3 1.4.0'da o API yok.
10. **`Icons.*` yerine `FlowGlyphs`/Canvas ikonlar** — `material-icons-extended` bağımlılığı yok; geometri ve ölçüler Flow'dan korunmuş.

---

## Kopyalanabilir kod (upstream'de bizden iyi yazılmış bloklar)

1. `references/flow/.../gesture/PlayerDragGestures.kt:583-597` — `finally` koruması; iptal edilen coroutine'de jest durumunu sıfırlıyor (Bulgular §2).
2. `references/flow/.../ui/screens/player/stage/VideoStageControls.kt:158-169` — `onPlayPause`'ın bitiş/oynatma/duraklatma dallanması; tek blok, tek bağımlılık (`replay()`).
3. `references/flow/.../controls/TopBarToggleIconButton.kt:42-108` — açık/kapalı üst bar düğmesi: kabuk + `IconToggleButton` semantiği + ToggleOn/Off haptiği (Bulgular §9).
4. `references/flow/.../gesture/DoubleTapSeekZones.kt:1-28` — saf fonksiyon, testi de var (`app/src/test/.../DoubleTapSeekZonesTest.kt`); bizdeki `/3` sabitinin yerine geçer.
5. `references/flow/.../ui/components/shared/MediaSeekBar.kt:117-134` — `SliderState` + `isScrubbing` + `snapshotFlow`: playhead'i composition'dan çıkarıp layout/draw'a taşıyan blok (Bulgular §11). `Slider(state=…)` aşırı yüklemesi bizim material3'te `onValueChange` almadığı için birebir taşınamaz; `isScrubbing` fikri taşınabilir.

---

## Kapsam — neye bakmadım / doğrulayamadım

- **Birebir aynı kopyalar** (bulgu yok, yalnız paket + başlık farkı): `controls/PlayerEdgeScrim.kt`,
  `controls/PlayerInsets.kt` (`EasedInsets.kt`'nin `insetPadding`'i; `rememberEasedInset` çıkarıldı),
  `controls/PlayerIconButton.kt` (`shapes` çıkarıldı), `gesture/GestureLevelSteps.kt`,
  `gesture/PlayerDragClaim.kt`, `gesture/PlayerDragDetector.kt`, `motion/PlayerGestureThresholds.kt`,
  `settings/PlayerQualitySummary.kt`.
- **Derleme/çalıştırma yapılmadı** (denetim salt-okunur): Media3'ün `STATE_ENDED` davranışı,
  TalkBack duyurusu ve Compose yeniden kompozisyon sayıları **kaynak koddan** çıkarıldı
  (`~/.tmp/m3src` altındaki `media3-*-sources.jar`), cihazda ölçülmedi.
- **Kopyalanmayan 117 dosya incelenmedi** (upstream ana kaynakta 135 dosya var, biz 18 tanesini aldık) (mini player, ambient, kuyruk/altyazı sheet'leri,
  canlı sohbet, immersive policy, motion/*, info/*, subtitle/*, surface/*) — bunlar bilinçli olarak
  kapsam dışı (ADR-0005 tablosu); aralarında "kopyalanabilir" olan tek tek seçilmedi.
- **`settings/PlayerSettingsMainPage.kt` ve `settings/PlayerSettingsState.kt` denetim sırasında
  değiştirildi** (git: `M`); okuduğum hâlleri üzerinden bulgu çıkarmadım, yalnız meşru sapma olarak
  andım. `EytbPlayerScreen.kt` de aynı sebeple satır numarası kayabilir.
- **Ölçülmedi**: parlaklık/ses jestinin gerçek cihazda algılanan eşikleri, sarmal haptikleri,
  düğme basış ölçekleri — Flow'un sabitleri birebir korunduğu için metrik olarak sapma yok.
