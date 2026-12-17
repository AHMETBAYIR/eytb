# eytb neyin üzerine kurulu

Bu dosya, projenin hangi koda ve hangi fikre dayandığını kaydeder. Lisans uyumu için
de gereklidir: eytb **GPL-3.0**'dır (tam olarak sürüm 3; sonraki sürümlere otomatik
geçiş klozu **yok**) ve extractor GPL-3 olduğu için bu değiştirilemez. Sonraki-sürüm
klozu bu depoda yalnız **üst kaynak projelerin kendi lisanslarını** anlatırken görünür
(aşağıdaki tabloda olduğu gibi); eytb'nin kendi lisansı hiçbir yerde öyle değildir.
Gerekçe: ADR-0005 — Flow ve LibreTube v3-only, dolayısıyla birleşik eser v3 ile dağıtılır.
F-Droid metadata'sındaki karşılığı `GPL-3.0-only`, `LICENSE` dosyası GPLv3 metnidir.

## Çalışma zamanı bağımlılıkları

| Bileşen | Lisans | Ne için |
|---|---|---|
**NewPipeExtractor** `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (JitPack) | **GPL-3.0-or-later** | YouTube'dan veri çekmenin **tek** yolu. `:data-extractor` içinde `implementation` ile tutulur; `:app` bu tipleri görmez |
**Media3 / ExoPlayer** `1.11.1` (`exoplayer`, `exoplayer-dash`, `session`, `ui`, `transformer`, `datasource`) | Apache-2.0 | Oynatma, oturum, bildirim, DASH, muxing |
**Jetpack Compose + Material3** (BOM 2025.10.01) | Apache-2.0 | Arayüz |
**AndroidX Lifecycle / Room** | Apache-2.0 | Yaşam döngüsü, yerel indeks |
**Cronet** `org.chromium.net` (Chromium) | BSD-3-Clause | HTTP/2 + QUIC. **Modül hazır, henüz bağlanmadı** |
**jsoup** (extractor'ın çektiği) | MIT | HTML ayrıştırma |
**protobuf-javalite** | BSD-3-Clause | InnerTube protobuf |
**Rhino / rhino-engine** | MPL-2.0 | Extractor'ın JS yorumlayıcısı (runtime bağımlılığı) |
**yt-dlp-ejs çözücü scriptleri** (`yt.solver.lib.min.js`, `yt.solver.core.min.js`, 0.9.0) | Unlicense + MIT + ISC | `n`-sig çözümü (`:data-extractor` kaynakları `dev/eytb/data/ejs/`, lisans dosyası yanında; `YoutubeNsigSolver`) |
**nanojson** | Apache-2.0 | JSON |
**Kotlin stdlib** | Apache-2.0 | Dil |
**JUnit 5** (yalnızca test) | EPL-2.0 | Testler |

**Yasak olanlar:** `media3-cast` (kapalı kaynak Google Cast SDK — GPL-3 ile birleştirilemez),
`media3-decoder-ffmpeg` (gerekmiyor; `Transformer` transmux yeterli).

## Fikir olarak alınanlar — **kod değil**

Bu projelerin *tasarımı* okundu; hiçbirinden kopyala-yapıştır yapılmadı. Ölçüm
(2026-12-12): `NewPipeContentSource.kt` (bizim, 248 satır) ile LibreTube'un
`NewPipeMediaServiceRepository.kt` (520 satır) arasında **ortak 3 uzun satır** var ve
üçü de `import` ifadesi.

| Kaynak | Alınan fikir | Nerede |
|---|---|---|
**LibreTube** (GPL-3.0) | Tek `MediaServiceRepository` arayüzü + üstünde decorator; extractor→model eşlemesinin şekli | `:gate` (`ContentSource` + `GatedContentSource`) |
**DetoxDroid** (GPL-3.0-only) | Bütçenin **program penceresi açılışına** çıpalanması; saat hilesine dayanıklı `TrustedClock`; PIN deneme merdiveni | `:policy`, `:auth` |
**ScreenTime** (Unlicense) | Minimal kullanım defteri şeması | `:policy/BudgetLedger` |
**yt-dlp** (Unlicense) | İndirme hattı semantiği: `.part` + yeniden adlandırma, devam ettirme, geçici 403'ü kalıcı hatadan ayırma, format seçimi | `:download` |
**NewPipe** (GPL-3.0) | Kanal sekmelerinden akış okuma, PO token'ın bu sürümde gereksizliği, canary fikri | `:data-extractor`, `:canary` |
**NewPipe** (GPL-3.0) | Abonelik dosyası **biçimi** (`subscriptions[]` + `service_id`/`url`, 0 = YouTube) ve "YouTube dışı abonelik alınmaz" kuralı; ayrıştırma ve yazma bizim (NewPipe Jackson + Room'a yazıyor, bizde tek yazma yolu ebeveyn allowlist'i) | `:gate/ChannelImport.kt`, `app/…/ImportSection.kt` (ticket 15) |

## Sıfırdan yazılanlar

`:policy`, `:gate`, `:auth`, `:data-index`, `:index-room`, `:download`, `:playback`,
`:net`, `:app` ve `:canary` — hepsi bu proje için yazıldı. Kararların gerekçeleri
`docs/adr/` altında.

## Yeniden kullanım politikası — **kopyala, uyarla, atıf ver**

ADR-0005: UI kodu ve ek özellikler **kopyalanarak** alınır; sıfırdan yazılmaz.

- Kopyalanan her dosyanın başına kaynak + lisans başlığı konur.
- Kullanmadığımız özellikler **silinir** (kopyalamanın tek gerçek riski ölü kod).
- Veri modeli bizim DTO'muza eşlenir; iki model yan yana yaşamaz.
- **İçerik kapısını atlayan kod kopyalanmaz** (ADR-0001).
- Her kopyalama `docs/ATTRIBUTION.md`'deki tabloya yazılır.

### Kopyalanan dosyalar

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/theme/FlowPalettes.kt` | `ui/flow/ui/theme/FlowPalettes.kt` | 55 |
| `ui/theme/PaletteColors.kt` | `ui/flow/ui/theme/PaletteColors.kt` | 184 |
| `ui/theme/Type.kt` | `ui/flow/ui/theme/Type.kt` | 156 |
| `ui/theme/ArtworkScrimColors.kt` | `ui/flow/ui/theme/ArtworkScrimColors.kt` | 41 |
| `ui/theme/PlayerScrimColors.kt` | `ui/flow/ui/theme/PlayerScrimColors.kt` | 55 |
| `ui/theme/Theme.kt (enum'lar)` | `ui/flow/ui/theme/ThemeMode.kt + ThemeVariant.kt` | 34 |
| `ui/components/shared/MediaBadges.kt` | `ui/flow/ui/components/shared/MediaBadges.kt` | 70 |
| `ui/components/shared/WatchProgressIndicators.kt` | `…/shared/WatchProgressIndicators.kt` | 52 |
| `ui/components/shared/VideoMetadataLine.kt` | `…/shared/VideoMetadataLine.kt` | 31 |
| `ui/components/shared/MediaSeekBar.kt` | `…/shared/MediaSeekBar.kt` | 151 |
| `ui/components/shared/MediaSeekTrackDrawing.kt` | `…/shared/MediaSeekTrackDrawing.kt` | 76 |
| `ui/components/shared/FlowInteractionModifiers.kt` | `…/shared/FlowInteractionModifiers.kt` | 107 |
| `ui/components/shared/FlowLoadingIndicator.kt` | `…/shared/FlowLoadingIndicator.kt` | 48 |
| `ui/components/shared/card/MediaVideoCard.kt` | `…/card/MediaVideoCard.kt` | 58 |
| `ui/components/shared/card/VideoCardStacked.kt` | `…/card/VideoCardStacked.kt` | 85 |
| `ui/components/shared/card/VideoCardThumbnail.kt` | `…/card/VideoCardThumbnail.kt` | 134 |
| `ui/components/videoplayer/controls/PlayerTransportControls.kt` | `…/videoplayer/controls/PlayerTransportControls.kt` | 304 |
| `ui/components/videoplayer/controls/PlayerTimePill.kt` | `…/videoplayer/controls/PlayerTimePill.kt` | 105 |
| **toplam (19 dosya)** | | **1746** |

**Ticket 19 — Kanallar sekmesi** (aynı politikayla kopyalandı: başlık + özellik çıkarımı +
veri modeli eşlemesi; abone sayısı, paylaş, bildirim zili, oynatma listesi çipleri ve
sekmeler **silindi**):
| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/screens/channel/ChannelScreen.kt` | `ui/flow/ui/screens/channel/ChannelScreen.kt` | 232 |
| `ui/screens/channel/ChannelRequestErrorState.kt` | `ui/flow/ui/screens/channel/ChannelRequestErrorState.kt` | 58 |
| `ui/components/channel/ChannelCards.kt` | `ui/flow/ui/components/channel/ChannelCards.kt` | 97 |
| `ui/components/channel/ChannelHeaderSection.kt` | `ui/flow/ui/components/channel/ChannelHeaderSection.kt` | 105 |
| `ui/components/shared/ChannelAvatar.kt` | `ui/flow/ui/components/shared/ChannelAvatar.kt` | 113 |
| `ui/components/shared/FlowStates.kt` | `ui/flow/ui/components/shared/FlowStates.kt` | 114 |
| **toplam (6 dosya)** | | **719** |

Ticket 19 notu: `references/flow` ağacında `ui/components/shared/channel/` yok; kanal
bileşenleri `ui/components/channel/` altında. Ticket metnindeki yol bu yüzden kaynak
tablosunda gerçek yolla yazılı. `ChannelScreen.kt`'te Hilt, Paging 3, sekmeler
(`ChannelTabKind`/`HorizontalPager`), paylaş, ızgara geçişi ve kanal içi arama çıkarıldı;
`ChannelHeaderSection`'dan banner, abone ol, bildirim zili, not, AI bandı ve
abone/görüntüleme sayıları çıkarıldı; `ChannelAvatar`'da Coil yerine eytb'nin
`RemoteImage`'ı ve baş harf yedeği var.

**Ticket 36 — Kanal sayfası = Flow'un orijinali** (ürün sahibi: *"channels page must look
like original flow channel page"*). Sekmeler **sabit ve ürün kararı**: Videolar · Canlı ·
Oynatma listeleri · Hakkında. Kaynak dosyaların başlıkları kaynak yolu + GPL-3.0 taşıyor;
her birinde özellik çıkarımı yazılı.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/screens/channel/ChannelScreen.kt` | `ui/flow/ui/screens/channel/ChannelScreen.kt` | 89 |
| `ui/screens/channel/ChannelContent.kt` | `ui/flow/ui/screens/channel/ChannelContent.kt` | 477 |
| `ui/screens/channel/ChannelScreenTab.kt` | `ui/flow/ui/screens/channel/ChannelScreenTab.kt` | 46 |
| `ui/screens/channel/ChannelUiState.kt` | `ui/flow/ui/screens/channel/ChannelUiState.kt` | 46 |
| `ui/screens/channel/ChannelTabController.kt` | `ui/flow/ui/screens/channel/ChannelTabController.kt` | 174 |
| `ui/screens/channel/ChannelRequestErrorState.kt` | `ui/flow/ui/screens/channel/ChannelRequestErrorState.kt` | 58 |
| `ui/components/channel/ChannelAboutSection.kt` | `ui/flow/ui/components/channel/ChannelAboutSection.kt` | 120 |
| `ui/components/channel/ChannelCards.kt` | `ui/flow/ui/components/channel/ChannelCards.kt` | 97 |
| `ui/components/channel/ChannelHeaderSection.kt` | `ui/flow/ui/components/channel/ChannelHeaderSection.kt` | 118 |
| `ui/components/channel/ChannelTabRow.kt` | `ui/flow/ui/components/channel/ChannelTabRow.kt` | 84 |
| `ui/components/channel/ChannelReadingPane.kt` | `ui/flow/ui/components/channel/ChannelReadingPane.kt` | 46 |
| **toplam (11 dosya)** | | **1353** |

Ticket 36'da **kopyalanmayanlar** (hepsi bilinçli, gerekçe dosyaların kendi başlıklarında):
`ChannelViewModel.kt` (Flow'un Hilt + Paging + Room veri katmanı — biz `:gate`'in
`ContentSource`'una bağlanıyoruz), `ChannelCommunityController.kt` (topluluk gönderisi yok),
`ChannelRequestDiagnostics.kt` (Flow'a özgü tanı), `ChannelSearchResults.kt` (kanal içi arama
yok), `SectionTarget.kt` (Home rafları yok), `ChannelBanner.kt` (ürün kararı: banner yok —
baş harf bloğu). Çağrısı olmayan kopya ölü kod olurdu (ADR-0005).

Ticket 36'da **elle yazılanlar** (kopya değil, çünkü Flow'un karşılığı Coil/Paging/`MediaItem`
taşıyor ya da karşılığı yok): `ui/components/channel/ChannelPlaylistRow.kt` (107 — Flow'un
`PlaylistCard` LIST satırının **geometrisi** alındı, gövdesi değil: kapak yok, çünkü kanal
listesi künyesi adres taşımaz), `ChannelPlaylistRoute.kt` (255 — kanal listesi detayı;
Flow'un liste detayı `MediaItem` yani adres taşıyan bir kuyruk kuruyor, ADR-0001 gereği
kopyalanmaz), `PlaylistFilterLog.kt` (53 — liste süzgeci makbuzları),
`:gate/ChannelPlaylist.kt` (74 — yeni kapı yüzeyi) ve `:data-extractor`'daki
`channelPlaylists` / `playlistItems` / `channelDetails` eşlemeleri.

Ticket 36 ek kapsamı ("playlists must be saveable to my own library") tamamen **bizim**:
`:lists/SavedChannelPlaylist.kt` (86 — kayıt modeli + `savedPlaylistEmptiness` boşluk kuralı),
`SqlitePlaylistStore` v2 (`saved_channel_playlists` tablosu; v1→v2 göçü yalnız tablo ekler),
`PlaylistsTab.kt`'teki "Kanaldan kaydedilenler" bölümü ve `ChannelPlaylistRow`'daki yer imi
(`FlowGlyphs.Bookmark`/`BookmarkFilled`, yol verisi Material Icons, Apache-2.0). Kaydetmek
izin vermez: liste açıldığında öğeler yine `GatedContentSource.playlistItems`'tan geçer.


**Ticket 30 — Oynatıcı + Oynatıcı Ayarları** (ürün sahibi kararı: "evet direkt kopyası olsun";
ekran `docs/design/reference/flow-player-settings.png`). Başlıklar: kaynak yol + GPL-3.0.
Özellik çıkarımları dosyaların kendi başlıklarında tek tek yazılı; en büyük çıkarımlar
**otomatik oynatma satırı**, canlı sohbet, not, eşkolayzır, ambient, küre/360, cast, PiP,
SponsorBlock ve mini player.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/shared/FlowListRows.kt` | `…/shared/FlowListRows.kt` | 316 |
| `ui/components/shared/SegmentedList.kt` | `…/shared/SegmentedList.kt` | 26 |
| `ui/components/shared/FlowSwitch.kt` | `…/shared/FlowSwitch.kt` | 41 |
| `ui/components/shared/FlowSheetHeader.kt` | `…/shared/FlowSheetHeader.kt` | 161 |
| `ui/components/shared/FlowBottomSheet.kt` | `…/shared/FlowBottomSheet.kt` | 302 |
| `ui/components/shared/MediaQualitySelector.kt` | `…/shared/MediaQualitySelector.kt` | 45 |
| `ui/components/shared/MediaAudioTrackRow.kt` | `…/shared/MediaAudioTrackRow.kt` | 40 |
| `ui/components/shared/MediaPlaybackSpeedPicker.kt` | `…/shared/MediaPlaybackSpeedPicker.kt` | 67 |
| `ui/components/shared/MediaPlaybackSpeedSlider.kt` (yalnız seviye listesi) | `…/shared/MediaPlaybackSpeedLevels.kt` | 27 |
| `ui/components/shared/GestureLevelOverlays.kt` | `…/shared/GestureLevelOverlays.kt` | 186 |
| `ui/components/videoplayer/settings/PlayerSettingsSheet.kt` | `…/videoplayer/settings/PlayerSettingsSheet.kt` | 176 |
| `ui/components/videoplayer/settings/PlayerSettingsMainPage.kt` | `…/settings/PlayerSettingsMainPage.kt` | 104 |
| `ui/components/videoplayer/settings/PlayerSettingsPages.kt` | `…/settings/PlayerSettingsPages.kt` | 159 |
| `ui/components/videoplayer/settings/PlayerQualitySummary.kt` | `…/settings/PlayerQualitySummary.kt` | 32 |
| `ui/components/videoplayer/controls/VideoPlayerTopBar.kt` | `…/controls/VideoPlayerTopBar.kt` | 211 |
| `ui/components/videoplayer/controls/PlayerBottomBar.kt` | `…/controls/PlayerBottomBar.kt` | 200 |
| `ui/components/videoplayer/controls/PlayerIconButton.kt` | `…/controls/PlayerIconButton.kt` | 66 |
| `ui/components/videoplayer/controls/PlayerQualityLabel.kt` | `…/controls/PlayerQualityLabel.kt` | 73 |
| `ui/components/videoplayer/controls/PlayerEdgeScrim.kt` | `…/controls/PlayerEdgeScrim.kt` | 44 |
| `ui/components/videoplayer/controls/EasedInsets.kt` (yalnız `insetPadding`) | `…/controls/PlayerInsets.kt` | 48 |
| `ui/components/videoplayer/gesture/PlayerDragGestures.kt` | `…/gesture/PlayerDragGestures.kt` | 325 |
| `ui/components/videoplayer/gesture/PlayerDragDetector.kt` | `…/gesture/PlayerDragDetector.kt` | 75 |
| `ui/components/videoplayer/gesture/PlayerDragClaim.kt` | `…/gesture/PlayerDragClaim.kt` | 31 |
| `ui/components/videoplayer/gesture/GestureLevelSteps.kt` | `…/gesture/GestureLevelSteps.kt` | 55 |
| `ui/components/videoplayer/motion/PlayerGestureThresholds.kt` | `…/motion/PlayerGestureThresholds.kt` | 86 |
| `ui/screens/player/PlaybackSpeedPolicy.kt` | `…/screens/player/PlaybackSpeedPolicy.kt` | 60 |
| **toplam (26 dosya)** | | **2956** |

Ticket 30'da **elle yazılanlar** (kopya değil, dikişler ve zorunlu boşluklar):

| Dosya | Neden |
|---|---|
| `app/…/EytbPlayerScreen.kt` (664) | Ekranın kendisi: `Playback` bağlantısı, üç dikiş, `PlayerView` interop |
| `…/videoplayer/settings/PlayerSettingsState.kt` (141) | **Dikiş 1**: Flow `EnhancedPlayerState` → bizim, `Tracks`'ten türeyen durum |
| `…/shared/FlowSegmentedRow.kt` (97) | M3 **Expressive** `SegmentedListItem` eytb'nin material3 1.4.0'ında yok; eşdeğeri yazıldı |
| `…/shared/FlowGlyphs.kt` (132) | `material-icons-extended` bağımlılığı yok; 12 glif `ImageVector` olarak. Yol verisi Material Icons (Apache-2.0) |
| `tools/copyflow.sh` | Kopyalama yardımcısı (başlık + paket adı dönüşümü) |

Ticket 30 notu: `PlayerControlsAutoHideEffects.kt`, `FlowSectionHeader.kt`, `FlowRowGroup.kt`,
`FlowNavRow.kt` bu Flow revizyonunda **yok** — ilk üçü `PlayerControlsOverlay.kt`'te, son üçü
`FlowListRows.kt`'te yaşıyor. `VideoPlayerSurface.kt` ve `DraggablePlayerLayout.kt`
kopyalanmadı: ikisi de Flow'un `EnhancedPlayerManager` singleton'ına, PiP/ambient/360 yüzeyine
ve mini-player navigasyonuna bağlı (bkz. `docs/handoff/30-wiring.md`).

**Ticket 34 — Altyazı + kalite menüsü** (ürün sahibi: *"başka istemcilerin kaliteli kodunu
implemente et"*). Burada **kopyalanan şey mekanizmanın kendisi**, icat edilmiş bir menü değil.
Ölçülen gerçek: `NewPipeExtractor v0.27.1` çok-temsilli VOD MPD'si üretmiyor (JAR'da yalnız
`YoutubeProgressiveDashManifestCreator`, `YoutubeOtfDashManifestCreator`,
`YoutubePostLiveStreamDvrDashManifestCreator` var), yani kalite değişimi **yeniden hazırlama**
demek — LibreTube'ın SABR'sız yolda yaptığı da bu.

| Kaynak (LibreTube, GPL-3.0) | Hedef (eytb) | Satır |
|---|---|---|
| `services/AbstractPlayerService.kt` — `SET_RESOLUTION` (173-180) ve `SET_CAPTION_TRACK` (182-200) | `playback/QualitySwitch.kt` + `EytbPlayerScreen.applyTextOverride` | 53 |
| `ui/views/CustomExoPlayerView.kt` — `getAvailableResolutions` (1006-1016), `onQualityClicked` (1018-1044) | `TrackSelector.videoOptions` (aşağıdaki NewPipe satırıyla birlikte) | — |
| `obj/VideoResolution.kt` (`name`, `resolution`) | `PlayerSettingsState.qualityRowsOf` (`label`, `height`) | — |

| Kaynak (NewPipe, GPL-3.0) | Hedef (eytb) | Satır |
|---|---|---|
| `util/ListHelper.java` — `getSortedStreamVideosList` (yükseklik başına **tek** satır, çözünürlük azalan) | `data-extractor/TrackSelector.videoOptions` | — |
| `player/helper/PlaybackParameterDialog.java` | **kopyalanmadı**: okundu, içinde video/ses **kalitesi** yok — hız/perde/`skipSilence` diyaloğu. Kalite seçimi NewPipe'da `ListHelper` + `TrackSelectionParameters` üzerinden yürüyor, o yüzden yukarıdaki iki satır kullanıldı | — |

Ticket 34'te **elle yazılanlar**: `VideoOption` DTO'su (`:gate` — kimlik + yükseklik + kodek +
bit hızı, **adres yok**), `TrackSelector.ranked` (AV1 → VP9 → H.264 sırasının menüyle tek
kaynaktan üretilmesi), `PlaybackService.resolveStreams(option)` (kimliği kapıya geri verme),
`QualitySwitch.effectiveStartMs` (açık konumun devam işaretini yenmesi). LibreTube'da kalite
`TrackSelectionParameters.setMin/MaxVideoSize` ile seçiliyor çünkü onun kaynağı tüm temsilleri
taşıyor; bizim kaynağımız taşımadığı için aynı yerden **yeniden hazırlama** yapılıyor.

**Ticket 31 — Uzun basma menüsü + indirme popup'ları** (ürün sahibi: *"videoya basılı tutma
ve indirme popup'ları aynen Flow'unki gibi olsun, kodu kopyala"*). Başlıklar: kaynak yol +
GPL-3.0; özellik çıkarımları dosyaların kendi başlıklarında tek tek yazılı.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/shared/quickactions/QuickActionsSheet.kt` | `…/shared/quickactions/QuickActionsSheet.kt` | 259 |
| `ui/components/shared/quickactions/VideoQuickActionsSheet.kt` | `…/quickactions/VideoQuickActionsSheet.kt` | 180 |
| `ui/components/shared/quickactions/QuickActionsHost.kt` | `…/quickactions/QuickActionsHost.kt` | 74 |
| `ui/components/shared/quickactions/QuickActionMessage.kt` | `…/quickactions/QuickActionMessage.kt` | 36 |
| `ui/components/shared/MediaDownloadSheet.kt` | `…/shared/MediaDownloadSheet.kt` | 166 |
| `ui/components/shared/MediaDownloadPrompt.kt` | `…/shared/MediaDownloadPrompt.kt` | 131 |
| `ui/components/shared/DownloadSheetFrame.kt` | `…/shared/DownloadSheetFrame.kt` | 95 |
| `ui/components/shared/DownloadSheetChoices.kt` | `…/shared/DownloadSheetChoices.kt` | 90 |
| `ui/components/shared/DownloadChoiceTile.kt` | `…/shared/DownloadChoiceTile.kt` | 93 |
| **toplam (9 dosya)** | | **1124** |

Ticket 31'de **elle yazılanlar** (kopya değil): `DownloadStatus.kt` (43 — `:download`ın altı
hâlinin arayüze indirgenmesi; hiçbir istemcide karşılığı yok), `FlowGroupButtons.kt` (86 —
material3 1.4.0'da Expressive `FilledTonalButton`/`ToggleButton` yok), `VideoQuickActionsState.kt`
(115 — Flow'un `QuickActionsViewModel`'i Hilt + Room + kuyruk taşıyor; ADR-0005 §"Fork değil,
vendoring"), `DownloadSheetChoices`'ın kalite/boyut hesabı (`:gate` DTO'sundan).

Ticket 31'de **kopyalanmayanlar** (gerekçeleri dosya başlıklarında): "YouTube'da aç" ve paylaş
(**kapıyı atlar**, ADR-0001), beğeni/beğenmeme, kanal engelleme (bizde allowlist),
oynatma listesine ekle/kuyruk (ticket 21 menüde yok), uyku zamanlayıcı, `MediaDownloadSheetCompact`
(bizde tek kalite/tek ses parçası var — kopyalansaydı boş bir form kalırdı), Flow'un kalite
kataloğu + WiFi/hücresel kısıtı + toplu indirme. **"Geçmişten kaldır" de çıktı**: geçmiş silme
yalnız ebeveynin işi (`AGENTS.md` Değişmezler; ticket 20).

**Ticket 16 — Altyazı (veri yolu + seçim kuralları)** (aynı politika: başlık + özellik
çıkarımı + veri modeli eşlemesi; kaynak commit `1ee128f`). Filtre: hiçbiri izin verilmeyen bir
videoya yeni yol açmıyor — hepsi **kapıdan geçmiş tek videonun içindeki** parça seçimi.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `player/media/MediaLoader.kt` (468-545 `mergeSubtitleSourcesIfNeeded`) | `:playback/SubtitleSources.kt` | 171 |
| `player/media/MediaLoader.kt` (547-576 `SubtitleLoadErrorHandlingPolicy`) | `:playback/SubtitleSources.kt` (aynı dosya) | — |
| `player/stream/CaptionTrackResolver.kt` (153-183 `bestMatch`, `baseLanguage`) | `app/…/PlayerSubtitleChoice.kt` | 74 |

Ticket 16'da **kopyalanmayanlar**: `CaptionTrackResolver.resolveTracklist()` +
`ResolvedCaption`/`CaptionFormat` (Flow InnerTube yanıtını doğrudan okuyor; bizde yanıt
extractor'da kalıyor — kopyalamak ikinci bir veri modeli doğururdu, ADR-0005 kural 2);
`timedTextUrl()` (`fmt=` parametresini extractor kuruyor); `Srv3SubtitleParser` + 
`FlowSubtitleDecoderFactory` (yalnız `fmt=srv3` için; Media3'ün `TtmlParser`'ı var);
`SubtitleTimingCard` (gecikme), `SubtitleCustomizer`/`SubtitleStyle` (stil),
`LocalSubtitleFiles` (yerel dosya), `SubtitleSelection` (URL ile seçim — bizde URL denetleyiciye
hiç gitmiyor). Ticket 16'da **elle yazılanlar**: `:gate.SubtitleTrack` DTO'su,
`:data-extractor/Subtitles.kt` (mime beyaz listesi + benzersiz kimlik; hiçbir istemcide
karşılığı yok), `subtitle_default_on` tercihi ve `Tracks` → seçim eşlemesi.

**Ticket 21 — Listeler sekmesi** (aynı politikayla kopyalandı: başlık + özellik çıkarımı +
veri modeli eşlemesi). Kaynak commit `1ee128f`.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/shared/MediaRow.kt` (30-155) | `ui/flow/ui/components/shared/MediaRow.kt` | 127 |
| `ui/components/shared/FlowReorderButtons.kt` (1-35) | `…/shared/FlowReorderButtons.kt` | 53 |
| `ui/screens/playlists/PlaylistCompactRow.kt` (31-80) | `…/screens/playlists/PlaylistCompactRow.kt` | 104 |
| `ui/components/library/PlaylistDetailHeader.kt` (129-230, 276-290) | `…/screens/playlists/PlaylistDetailHeader.kt` | 121 |
| `ui/screens/playlists/PlaylistsReorderList.kt` (44-100) | `app/…/PlaylistsTab.kt` | 296 |
| `ui/screens/playlists/PlaylistDetailDialogs.kt` (1-174) | `app/…/PlaylistsTab.kt` + `app/…/AddToPlaylistSheet.kt` | 296 + 229 |
| `ui/screens/playlists/PlaylistDetailList.kt` + `PlaylistDetailScreen.kt` | `app/…/PlaylistDetailRoute.kt` | 284 |
| `data/local/entity/PlaylistVideoCrossRef.kt` (1-25) + `data/local/dao/PlaylistDao.kt` (130-200, 227-280) | `:lists` (`Playlist.kt`, `PlaylistRules.kt`) + `app/…/SqlitePlaylistStore.kt` | 89 + 133 + 358 |
| **toplam (8 hedef dosya)** | | **1601** |

Ticket 21'de **kopyalanmayanlar** (gerekçeleri dosya başlıklarında): `PlaylistsScreen.kt` /
`PlaylistsGrid.kt` / `PlaylistsViewModel.kt` (müzik türü, Hilt, içe/dışa aktarma, ızgara);
`PlaylistDetailViewModel.kt` + `onPlayPlaylist(videos, …)` + `QueuePageSource` (**kapıyı
atlayan doğrudan oynatma yolu** — ADR-0001/ADR-0005); `PlaylistTransfer/File/Archive`,
`PlaylistDownload*`, `widget/playlist/*` (v1 dışı, ayrıca izinsiz kanaldan öğe getirebilir);
`PlaylistLikes`, `RemotePlaylist*`, `SavedPlaylistRefresh*` (sosyal/hesap senkronu);
`sh.calvin.reorderable` sürükleme (yeni bağımlılık, lisans doğrulanmadı — yerine yukarı/aşağı).

Ticket 21'de **elle yazılanlar**: `:lists` modülü (bizim ürünümüzün kuralları, hiçbir istemcide
karşılığı yok), `PlaybackQueue` (`:playback` — karar tablosu bizim), `AddToPlaylistSheet`
(Flow'da `AddAll` ayrı sayfa + uzak liste; bizde tek sayfa), `SqlitePlaylistStore` (Room yok).

**Ticket 13 — Tazelik şeridi ve "yeni videolar"** (başlık + özellik çıkarımı; kaynak commit
`1ee128f`). Düğmenin kendisi Flow'dan, **hangi videonun yeni olduğu** kuralı bizden
(`:gate/FeedSections.kt`; hiçbir istemcide karşılığı yok — NewPipe'ın eşiği "en eski abonelik
güncellemesi", bizimki son ziyaret damgası, ADR-0006 profiline bağlı).

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/shared/FlowNewItemsButton.kt` | `ui/flow/ui/components/shared/FlowNewItemsButton.kt` | 80 |

Ticket 13'te **kopyalanmayanlar**: yana kaydırıp kapatma (`SwipeToDismissBox`),
M3 Expressive küçük ölçüler ve `motionScheme` — gerekçeleri hedef dosyanın başlığında.
Tazelik şeridinin kendisi (`FreshnessStrip`) **elle yazıldı**: NewPipe'ın sürümü bir View +
`fragment_feed.xml`; bizim şerit tek satır metin + "Yenile", yani kopyalanacak bir gövde yok.
Yaş etiketi `:gate/UploadedAtText.kt`'ten geliyor (ticket 22), ikinci bir biçim yazılmadı.

**Ticket 26 — Arama ekranı** (başlık + özellik çıkarımı; kaynak commit `1ee128f`). Yalnız
**sunumsal** parça kopyalandı: arama alanı. Ekranın kendisi (`ui/screens/search/SearchScreen.kt`,
`SearchViewModel`, `SearchResults`, `SearchSuggestionsPanel`, `SearchFilterDialog`,
`SearchHistory*`) **kopyalanmadı** — o ekran YouTube'un tamamını ağdan arıyor (Paging 3 +
InnerTube `search` + öneri + filtre), bizim arama yolumuz yerel FTS4 indeksi (ADR-0003).
Kopyalanacak bir gövdeleri yok: bizim sorgumuz `MATCH`, onlarınki HTTP.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/shared/FlowSearchField.kt` | `ui/flow/ui/components/shared/FlowSearchField.kt` | 155 |

Ticket 26'da **kopyalanmayanlar** (gerekçeler hedef dosyanın başlığında): `PrivateKeyboard`
(arama geçmişi tutmuyoruz, klavye öğrenmesinden saklanacak sorgu yok), D-pad/uzaktan kumanda
dalı (`LocalDpadNavigation` Flow'a ait), `QueryEchoFilter` + `String` aşırı yüklemesi,
`Icons.Rounded.*` (→ `FlowGlyphs`, `Search` glifi elle eklendi).

Ticket 26'da **elle yazılanlar**: `app/…/SearchScreen.kt` (ekran, 250 ms debounce, boş/boş
sonuç/"hazırlanıyor" durumları, alan altı tek satır), `index-room/…/VideoSearch.kt` (sorgu
yolu + beş durum), `IndexDao.searchScoped` (allowlist süzgeci SQL'de), `EytbSearchEntry`
(`İzle` başlığındaki hap).

**Ticket 27 — İndirilenler sayfası** (başlık + özellik çıkarımı; kaynak commit `1ee128f`).
Flow'un indirme ekranı **ızgara + şerit + koleksiyon + seçim modu + müzik** taşıyor; eytb'de
yalnız satır anatomisi, "tümünü sil" onayı ve boş durum karşılık buldu — gerisi dosya
başlığındaki çıkarım listesinde.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/screens/library/DownloadsScreen.kt` (sayfa iskeleti) | `app/…/DownloadsScreen.kt` | 470 (hedef dosya) |
| `ui/components/library/DownloadRows.kt` (satır anatomisi) | `app/…/DownloadsScreen.kt` (aynı dosya) | — |

Ticket 27'de **kopyalanmayanlar** (gerekçeler hedef dosyanın başlığında): müzik indirmeleri,
koleksiyon/çalma listesi indirmeleri, seçim modu + araç çubuğu, depolama izni ve klasör
yeniden bağlama (`StorageAccess`/`OpenDocumentTree`/`DownloadsRecoveryCard`), çekme ile
yenileme (liste yerel defterden), sıralama/süzgeç/arama, durakla-devam ve "tümünü iptal",
`formatYouTubeRelativeTime` (tarih biçimi tek yerden: `formatAttemptTime`), satırda uzun
basma menüsü (paylaş/YouTube'da aç kapıyı atlardı — ADR-0001).

Ticket 27'de **elle yazılanlar**: `app/…/DownloadRows.kt` (satır modeli + durum/boyut
metinleri; hiçbir istemcide böyle bir ayrım yok, Flow'un `DownloadProgressUpdate`i Room'a
bağlı), `:download/DownloadProgressBoard.kt` (canlı ilerleme tahtası — defter durumu tutar,
ilerleme tutmaz), `:download/LibraryRoots.kt` (profil kökü + tek seferlik devralma, ADR-0006),
`EytbDownloadsEntry` (`İzle` başlığındaki simge).

**Ticket 34 — Yatay ızgara** (başlık + özellik çıkarımı). Tek dosya kopyalandı: sütun kuralı.
Grid **gövdesi** (`HomeFeedGrid.kt`, 180 satır) kopyalanmadı — Flow'un gövdesi 13 iç import
(satır planı, `rememberFeedGridPlan`, shorts şeridi, sonsuz kaydırma alt bilgisi, `homeFeedRows`)
taşıyor; eytb'nin karışık gövdesi (şerit + iki bölüm başlığı + kartlar) zaten var ve tek
`LazyVerticalGrid` olarak yeniden yazıldı (`app/…/EytbRoot.kt`, `ChildFeed`).

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/FeedGridLayout.kt` | `app/…/ui/flow/ui/components/FeedGridLayout.kt` | 165 → 190 (hedef dosya) |
| `ui/theme/Dimensions.kt` (`ItemSpacing = 12.dp`) | aynı dosya (`ItemSpacing`) | — |
| `ui/components/FeedGridPolicy.kt` (`FEED_MAX_AUTO_COLUMNS = 3`) | aynı dosya | — |

Ticket 34'te **kopyalanmayanlar** (gerekçeler hedef dosyanın başlığında): `WindowSizeClass`
bağımlılığı (600/840 dp eşiği **sayı olarak** alındı, `androidx.window` ağacı `:app`'e
girmedi), `HomeFeedColumns` (yerine eytb'nin `FeedLayout`'u), `VideoCardStyle` /
`LocalVideoCardPreferences` / `cardsBleed` / `thumbnailsBleed` (kart stili tercihi ve tam
genişlik taşan liste yok), `rowWidth` + `listContentPadding` (ızgarayla hizalanması gereken
ayrı liste satırı yok).

Ticket 34'te **elle yazılanlar**: `LazyGridItemScope.animateMediaListItem()` (Flow'un dosyasında
ızgara varyantı çıkarılmıştı; aynı üç sayı ızgara alıcısıyla tekrar yazıldı —
`app/…/shared/FlowInteractionModifiers.kt`), `ChildFeed`'in tek ızgara gövdesi ve tam genişlik
`span` öğeleri.

**Ticket 35 — Çevrimdışı sıralama + öneri** (başlık + özellik çıkarımı). Flow'un feed
**birleştirme** hattı kopyalandı, sıralayıcı **yazıldı**: `HomeFeedAssembly.kt` zaten
sıralayıcıyı parametre olarak alıyor (*"rank is the engine call, passed in so the whole
pipeline can be exercised without one"*), yani boru hattı onların, motor bizim. Dört dosya
`:data-index`'e taşındı — **`:app`'e değil**, çünkü orada Android'siz modül sınırı "ağ yok"
iddiasını derleme zamanında tutuyor (`OfflineRankerNoNetworkTest`).

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/screens/home/HomeFeedAssembly.kt` | `data-index/…/feed/FeedAssembly.kt` | 283 → 74 |
| `ui/screens/home/HomeFeedFilters.kt` | `data-index/…/feed/FeedFilters.kt` | 166 → 68 |
| `ui/screens/home/HomeFeedCache.kt` | `data-index/…/feed/FeedCache.kt` | 60 → 92 |
| `ui/screens/home/HomeChannelEnricher.kt` | `data-index/…/feed/ChannelNameRound.kt` | 64 → 40 |

Ticket 35'te **kopyalanmayanlar** (gerekçeler hedef dosyanın başlığında): abonelik çekme
(bizde **allowlist** var), "fresh subs" RSS ağı isteği, keşif/ilgili-video/komşu/hafıza
kovaları (`rawDiscovery`, `rawRelated`, `rawNeighbours`, `rawMemory` — ADR-0008: keşif yüzeyi
yok), kota karıştırıcısı (`HomeFeedMixer`/`blendFeedSources`/`homeFeedQuotas`: tek havuz var,
kesme yok), `onScreenIds` yenileme karıştırması (sayfalama yok), reklam/sponsor filtreleri
(`FeedExclusions` — reklam bizde yapısal olarak yok, ticket 25), avatar zenginleştirme
(`enrichAvatars`, `enrichMissingChannelMetadata` — ağ turu ve avatar alanı yok),
`insertBelowViewport` (geç gelen sayfa yok), `filterWatched` (bizde **silme** değil
**geri çekme**: ticket 35 kural 4), `dynamicFreshSubSlots` (abonelik sayısı yok).

Ticket 35'te **elle yazılanlar**: `data-index/…/feed/OfflineRanker.kt` (beş kural, her biri
kendi fonksiyonunda + `RankMetrics`), `data-index/…/feed/WatchSignal.kt` (geçmişin saf sınıfı:
`%3–%90` barajı `:playback`'te kalır, burada **sınıf** okunur), `index-room/…/FeedPool.kt` +
`IndexDao.feedPool` (allowlist süzgeçli havuz sorgusu), `app/…/FeedSignals.kt` (WatchRow →
sinyal eşlemesi), `ChildFeed`'in indeksten kuran gövdesi ve debug köprüsünün `feed` çıktısı
(sıra + kanal adı + kural metrikleri).

**Ticket 38 — Yatayda yan ray** (gezinme düzeni). Tek dosya kopyalandı: pencere sınıfından
gezinme düzenine giden karar. `FlowNavigationRail.kt` / `FlowNavigationChrome.kt` okundu ama
**kopyalanmadı**: Flow'un rayı `WideNavigationRail` (genişletilebilir, 96 dp) + "Daha fazla"
menüsü taşıyor ve kuralı `(expanded && mediumHeight) || (landscape && !mediumHeight)` — yani
**yönelime** bakıyor ve eşiği 840 dp; ticket 38 ise "genişlik ≥ 600 dp ise ray" diyor.

| Kaynak (Flow) | Hedef (eytb) | Satır |
|---|---|---|
| `ui/components/layout/FlowPaneScaffold.kt` | `app/…/EytbPaneScaffold.kt` | 52 → 46 |

Ticket 38'de **kopyalanmayanlar** (gerekçeler hedef dosyanın başlığında):
`androidx.window.core.layout.WindowSizeClass` + `computeWindowSizeClass` (600 dp **sayı
olarak** alındı, `androidx.window` ağacı `:app`'e girmedi — ticket 34 ile aynı karar),
`PaneScaffoldDirective` + `calculatePaneScaffoldDirective` (eytb'de liste-detay çift paneli
yok), `flowWindowDpSize()` (yerine çağıran `BoxWithConstraints.maxWidth` veriyor),
menteşe/posture (`currentWindowAdaptiveInfo` — karar yalnız genişliğe bakıyor).

Ticket 38'de **elle yazılanlar**: `EytbNavigationRail` (`app/…/EytbChrome.kt`) — `NavigationRail`
+ `NavigationRailItem` üzerine 80 dp'lik, sığmadığında kaydırılabilen ray; sekme ikonları
zaten Canvasla çizilen `EytbTabIcon`'dan geliyor, yani `Ebeveyn` kilit rozeti ray üzerinde de
aynı işaret. Kanıt: `reports/ticket-38/`.

**Parite #8 — geri alma yolları** (bibliyografya: `docs/parity/library.md` #4, #5, #8).
Kopyalanan bloklar fikir düzeyinde, imza değil:

| Kaynak (Flow) | Hedef (eytb) | Ne alındı |
|---|---|---|
| `data/local/dao/PlaylistDao.kt:140-157` (`takePlaylistVideos`) | `lists/…/PlaylistStore.kt` (`restore` KDoc) | silinen satırı **döndürme**: geri alınabilirlik |
| `data/local/dao/PlaylistDao.kt:183-189` (`restorePlaylistVideos`) | `lists/…/PlaylistRules.kt` (`insertAt`) + `app/…/SqlitePlaylistStore.kt` (`restore`) | satırı **ilk pozisyonuyla** geri koyma |
| `data/local/dao/WatchHistoryDao.kt:16-21` (`@Insert(IGNORE)`) | `playback/…/WatchStore.kt` (`restore`) | çakışmada **yeni** satır kalır (geri al eskisini yazmaz) |

**Parite #9 — feed** (bibliyografya: `docs/parity/feed-cards.md` #1-#3, #5, #15). Kopya
**iki yeni dosyada** toplandı: `app/…/FeedFrame.kt` ve `app/…/WatchProgressRevisions.kt`.

| Kaynak (Flow) | Hedef (eytb) | Ne alındı |
|---|---|---|
| `ui/screens/home/HomeFeedBody.kt:88-96,108-121,204-219` | `app/…/FeedFrame.kt` (+ `EytbRoot.ChildFeed`) | durumun kompozisyon dışında yaşaması, kaydırmanın `snapshotFlow` ile efektte okunması, "yüklenmedi" ile "boş"un ayrı dalları |
| `ui/screens/home/HomeUiStateNormalization.kt:6-24` | `app/…/FeedFrame.kt` (`feedVideos`) | çizimden önce tekilleştirme + değişmemiş listeyi `===` ile koruma |
| `ui/components/shared/card/VideoCardState.kt:76-110` | `app/…/WatchProgressRevisions.kt` | ilerleme: yazma **iter**, video başına türetilmiş state |

Parite #9'da **kopyalanmayanlar**: `FlowGridStates`/`rememberHomeGridStates`
(`SaveableStateHolder` + Hilt ViewModel'a bağlı; eytb'de durum `FeedSession`'da), sonsuz
kaydırma/paged source (ADR-0008: feed yerel indeksten, sayfalama yok), `LifecycleStartEffect`
ekran görünürlüğü olayı (eytb'de ekran geçişi `ChildFlow`'un `when`'i; dönüşte yükleme
kararı `FeedLoadKey` ile veriliyor).

**Ticket 52 — ilk açılış tanıtımı.** Kurallar ticket 51'de (`IntroFlow.kt`, saf durum
makinesi); çizim `app/…/IntroScreens.kt`.

| Kaynak (Flow) | Hedef (eytb) | Ne alındı |
|---|---|---|
| `ui/screens/onboarding/OnboardingScaffold.kt:76` | `IntroScreens.kt` (`introTopBarSpec`) | `Atla` üst barın **sağında**, metin düğmesi; 48 dp sarmalayıcı eklendi |
| `ui/screens/onboarding/OnboardingScaffold.kt:133-143` | `IntroScreens.kt` (alt bar) | tek ağırlıklı birincil düğme + ikincil metin düğmesi düzeni |
| `ui/screens/onboarding/OnboardingScreen.kt:59-60` | `IntroScreens.kt` (`BackHandler`) | geri tuşu ilk ekranda sisteme kalır |
| `ui/screens/onboarding/OnboardingModels.kt:10-31` | `IntroFlow.kt` (ticket 51) | adım enum'u + ilerleme/geri kuralları (`labelRes` silindi) |
| `ui/screens/onboarding/WelcomeStep.kt:114-138` | `IntroScreens.kt` (kaydırma) | kısa pencerede üst üste binmeme: içerik kaydırılır, birincil düğme altta sabit |

Ticket 52'de **kopyalanmayanlar**: 6 adımlı sihirbaz (`ChannelsStep`/`ImportStep` — kanal ekleme
ve içe aktarma eytb'de zaten `ParentScreen`'de, iki kaynak olurdu; `InterestsStep`/`ArtistsStep`/
`AlertsStep` — öneri havuzu zaten allowlist, ADR-0008; `ReadyStep` — bizde son durak "izlemeye
başla" değil Ebeveyn sekmesi), `Skip = next()` semantiği (`OnboardingScreen.kt:127`: tek adım
ilerletiyor, WELCOME'da gizli) ve `OnboardingViewModel` (253 satır, Hilt/`SavedStateHandle`) —
yerine ~140 satır çizim + `rememberSaveable` sıra.

### Uygulama simgesi — eytb logosu (kendi tasarımımız)

Önceki sürümlerdeki NewPipe logosu (beyaz üçgen, GPL-3.0) **0.12.6 (2026-12-16)** itibarıyla kaldırıldı.
Simge artık eytb'ye ait `docs/branding/eytb.png` kaynağından üretilir:

- `app/src/main/res/mipmap-*/ic_launcher_foreground.png` — gradyan play glifi; kırmızı zemin
  şeffaflaştırılıp beş yoğunlukta (mdpi 108 → xxxhdpi 432 px, 108×108 dp katman) üretildi.
  Glif yüksekliği 48 dp (adaptive icon belgesindeki 48–66 dp aralığında), merkez kayması
  kaynaktaki gibi +3,46/−0,42 dp (görünür 72 dp alan varsayımı).
- `app/src/main/res/mipmap-*/ic_launcher_monochrome.png` — temalı simgeler için aynı glifin
  beyaz silueti (aynı alfa).
- `app/src/main/res/drawable/ic_launcher_background.xml` — kırmızı degrade zemin (kaynak
  logodan örneklenen üç durak: `#F83A41` → `#DE0E1A` → `#C8030B`); eski `res/values/colors.xml`
  (`#2E7D32` yeşil) kaldırıldı.

Üretim tek seferlik bir PIL betiğiyle yapıldı; kaynak logo değişirse aynı ölçülerle yeniden
üretilir (glif yüksekliği 48/108 dp, merkez kayması yukarıdaki gibi).

### Ticket 73 · 74 — çökme raporu (`:crash`)

**Kaynak: Flow (GPL-3.0), commit `1ee128f`.** `:crash` modülü Flow'un çökme raporlayıcısından
kopyalanmıştır; **redaksiyon ve dosya düzeni kopyalanmadı**, onlar bu depoda yazıldı (Flow
ham `throwable.message`'ı yazıyor, `×N` sayacı ve dosya tavanı yok).

| Kaynak (Flow) | Hedef (eytb) | Ne alındı |
|---|---|---|
| `utils/FlowCrashReportFormatter.kt:44-62` | `crash/…/CrashReportText.kt` (`render`) | başlık + ayırıcı çizgi düzeni; `Thread/Exception/Message` üçlüsü; `Device Info` bölümü sırası |
| `utils/FlowCrashReportFormatter.kt:70-79` | `crash/…/CrashRedactor.kt` (`frames`) | `topStackFrames` fikri — kare süzme/biçim; kırpma `… N more` ile |
| `utils/FlowCrashReportFormatter.kt:98` | `crash/…/CrashReportText.kt` (`count: ×N`) | tekrar sayacının `×N` gösterimi |
| `utils/FlowCrashHandler.kt:128-158` | `app/…/CrashRecorder.kt` (`Handler`) | `install()` deseni + `try/catch/finally` → varsayılan handler'a **her hâlükârda** devir |
| `utils/FlowCrashHandler.kt:213-231` | `app/…/CrashRecorder.kt` (`environment`) | `buildDeviceInfo`'nun `Build.*` alan seçimi (model, üretici, SDK, sürüm) |
| `utils/FlowCrashHandler.kt:169-197` | `crash/…/CrashStore.kt` (`writeAtomically`) | `use`/`try-finally` disiplini, tek dosyaya senkron yazma |
| `utils/FlowCrashReportFormatter.kt:10-20` | `crash/…/CrashReport.kt` (`CauseLine`) | `causes` listesi fikri (sınıf + mesaj, en fazla 8) |

Ticket 73'te **kopyalanmayanlar**: serbest metin breadcrumb (`recordPhase(phase, detail)` — bir
`String` parametresi var, yani bir çağıran video başlığı yazarsa hiçbir şey engellemez; §8.4 #4),
`MAX_CRASH_LOG_SIZE = 500_000` tek günlük + `.old` rotasyonu (aynı çökme 100 kez saklanır;
yerine parmak izi başına tek dosya, `×N`), `SharedPreferences`'a ikinci kopya (`last_crash` —
ikinci sızıntı yüzeyi), `Log.e` ile **tam mesaj + yığın** logcat'e (§8.2 logcat tamponunu yasaklar),
ve GitHub issue URL'i (`&logs=<çökme metni>` — log bir URL'in **içine** girer, §8.4 #7).

### SABR protokol çekirdeği (`:data-extractor`)

**Kaynak: Flow (GPL-3.0), commit `1ee128f`.** SABR/UMP çekirdeği Flow'un
`player/sabr/proto/SabrMessages.kt` ve `player/sabr/core/SabrRequestBuilder.kt` dosyalarındaki
alan haritası ve istek şekli örnek alınarak yazıldı; tel kodek ve çerçeveleme bu depoda
yenidir. Alan numaraları googlevideo 5.2.0 üretilmiş JS'iyle karşılaştırıldı; Flow'un
`ClientInfo` alanları burada **düzeltildi** (`hl=1`, `deviceMake=10`, `deviceModel=13`;
Flow `21/22/12` kullanıyordu) ve `ClientAbrState.playerTimeMs` int64 olarak kodlanıyor.

| Kaynak (Flow) | Hedef (eytb) | Ne alındı |
|---|---|---|
| `player/sabr/proto/SabrMessages.kt` | `data-extractor/…/SabrProto.kt` | Mesaj/alan haritası (`FormatId`, `MediaHeader`, `NextRequestPolicy`, `StreamProtectionStatus`, `SabrRedirect`, `SabrError`, `FormatInitializationMetadata`); çözücüler eytb'nin minimal protobuf okuyucusuyla yeniden yazıldı |
| `player/sabr/core/SabrRequestBuilder.kt` | `data-extractor/…/SabrProto.kt` (`encodeAbrRequest`) | `VideoPlaybackAbrRequest` + `ClientAbrState` + `StreamerContext` alan seçimi; seçili/tercih edilen format ayrımı |

`SabrUmp.kt` (özel non-LEB128 varint + UMP parçaları), `SabrClient.kt` (POST + UMP yanıt
çözümleme; URL/imza loglanmaz) ve `SabrConfig.kt` (player JSON'undan
`serverAbrStreamingUrl`/`videoPlaybackUstreamerConfig`/`adaptiveFormats`) bu depoda yazıldı.
**2026-12-17 istisnası:** `playback/…/SabrSeekPosition.kt` Flow'un
`player/sabr/integration/SabrSeekPosition.kt` dosyasının GPL-3.0 uyarlamasıdır (sahte
seek konumu + seekable Matroska extractor sarmalayıcısı; `SabrDataSource.open` zamanı
buradan çözer, `SabrStreamReader.open(startTimeMs)` ilk UMP isteğini `playerTimeMs=hedef`
yapar). Flow'un `SabrStreamController`/`SabrOrchestrator`/`SabrSegmentBuffer` kodu
alınmadı; oynatma yolu bizim `SabrStreamReader` + Media3 `ProgressiveMediaSource` olarak
kaldı.

### WebPO / BotGuard PO-token akışı (`:app`)

**Kaynak: `bgutils-js` 4.0.3 (MIT, LuanRT) — `ChallengeFetcher` / `BotGuardClient` /
`WebPoMinter` / `constants` ve `references/youtubei-js/examples/browser/web/src/main.ts`.**
Akışın sırası ve sabitleri (WAA `Create` + `GenerateIT` uç noktaları, `requestKey`
`O43z0dpjhgX20SCx4KAo`, public API anahtarı, `application/json+protobuf` /
`grpc-web-javascript/0.1` başlıkları, `vm.a(...)` → `asyncSnapshotFunction` →
`webPoSignalOutput[0]` → `mint` zinciri) buradan uyarlandı; Kotlin/WebView kodu bu depoda
yazıldı (`app/…/WebPoTokenProvider.kt`, `app/…/WebViewPoEvaluator.kt`). NewPipe
`PoTokenWebView.kt` yalnız WebView oturum deseni ve streaming tokenin visitorData'ya
bağlanması için referans alındı (bağımsız yazıldı, kod kopyalanmadı).

**Sayfa attestation'ı: Flow (GPL-3.0), commit `1ee128f` — `utils/potoken/PageBootstrap.kt`
(+ `PagePoToken.kt` akışı; Flow bunu PipePipe'ın `YoutubePageAttestationBootstrap`'ından
GPL-3.0 olarak uyarlamıştır; https://github.com/InfinityLoop1308/PipePipeClient).**
Ana sayfanın `ytcfg.set`/`window.ytAtN` challenge'ını ayrıştırma kuralları, `EVENT_ID`
prelude'u, WebView'un kendi UA'sının kullanılması, `CONTENT`/`SESSION` bağlama seçimi ve
`GenerateIT` + minter sırası `app/…/PageBootstrap.kt` ile `app/…/WebPoTokenProvider.kt`
içine uyarlandı (nanojson ve mevcut WebView değerlendiricisiyle; `PageBootstrap.kt`
Flow dosyasının GPL-3.0 uyarlamasıdır).

### Lisans sonucu

LibreTube ve Flow **GPL-3.0 (yalnız v3)** olduğu için eytb'nin lisansı **`GPL-3.0`**
olarak bildirilir; sonraki sürümlere otomatik geçiş klozu ADR-0005 ile kaldırıldı.
