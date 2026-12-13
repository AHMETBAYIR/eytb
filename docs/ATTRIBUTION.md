# eytb neyin üzerine kurulu

Bu dosya, projenin hangi koda ve hangi fikre dayandığını kaydeder. Lisans uyumu için
de gereklidir: eytb **GPL-3.0-or-later**'dır ve extractor GPL-3 olduğu için bu değiştirilemez.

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
**Rhino / rhino-engine** | MPL-2.0 | `n`-sig çözümlemesi |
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


### Lisans sonucu

LibreTube ve Flow **GPL-3.0 (yalnız v3)** olduğu için eytb'nin lisansı **`GPL-3.0`**
olarak bildirilir; "or later" ifadesi ADR-0005 ile kaldırıldı.
