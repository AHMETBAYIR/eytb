# 30: Oynatıcı + Oynatıcı Ayarları — Flow'un kodu, sıfırdan yazılmaz

**What to build:** Ürün sahibi hedefi birebir: `docs/design/reference/flow-player-settings.png`.
**Kural: bu ekranlar sıfırdan yazılmaz, Flow'dan kopyalanır** (ADR-0005). Elle yazım yalnız
kaçınılmaz dikişlerde.

**Blocked by:** 07 (oynatıcı)

**Kapsam:** 16 (hız seviyeleri + altyazı) ve 28 (kalite menüsü) **bu ticket'a devredildi.**
Ürün sahibi kararı: oynatıcı "direkt kopyası" olsun — menüler de kopyayla gelir.

**Status:** ready-for-agent

## Kopya manifesti (ölçülmüş)

Flow'da oynatıcı ağacı büyük: `ui/screens/player/` **106 dosya / 16.643 satır**,
`ui/components/videoplayer/` **135 dosya / 20.510 satır**. Hepsi kopyalanmaz — yarısı canlı sohbet,
not, dislike, ambient, shorts. Kopyalanacak **~18 dosya / ~5.700 satır**:

### A. Görsel dil (önce bunlar — ekranın "Flow gibi" görünmesini bunlar sağlıyor)
| Kaynak | Neden |
|---|---|
`ui/components/shared/FlowSectionHeader.kt` | **turuncu bölüm etiketleri** (`Video`, `Oynatma`) |
`ui/components/shared/FlowRowGroup.kt` | `#303030` kart grubu ve satır aralıkları |
`ui/components/shared/FlowNavRow.kt` | ikon + etiket + sağda değer `›` satırı |
`ui/components/shared/FlowSheetHeader.kt` | başlık + `✕` |
`ui/components/shared/FlowBottomSheet.kt` | drag handle + alt sayfa kabuğu |

### B. Ayarlar sayfası (5 dosya)
`ui/components/videoplayer/settings/` → `PlayerSettingsSheet.kt` (298), `PlayerSettingsMainPage.kt`,
`PlayerSettingsPages.kt` + yan dosyalar. Dikişler: `EnhancedPlayerState` → bizim oynatıcı durumu,
`QualityOption` → bizim (ticket 28), `LocalMediaNavigator` → bizim navigasyon, `R` → bizim kaynaklar,
`EqQuickPanel`/`equalizerSummary` → **atılır** (ekolayzır kapsam dışı).

### C. Kontroller
`PlayerTransportControls.kt` (zaten kopyalandı), `PlayerTimePill.kt` (kopyalandı),
`MediaSeekBar.kt` + `MediaSeekTrackDrawing.kt` (kopyalandı), `VideoPlayerTopBar.kt`,
`PlayerBottomBar.kt`, `PlayerControlsAutoHideEffects.kt`.

### D. Jest ve yüzey (kopyala + yeniden bağla)
`ui/components/videoplayer/gesture/PlayerDragGestures.kt` (597),
`motion/DraggablePlayerGestureHandler.kt` (576), `DraggablePlayerLayout.kt` (491),
`VideoPlayerSurface.kt` (481).

### E. KopyalanMAyacaklar
canlı sohbet (`LiveChatController`, `ChatReplay*`), `PlayerNotes`, `DislikeCountLoader`,
`ambient/AmbientFramePipeline`, `equalizer/*`, `audiocard/*`, `shorts/*`, engagement (beğeni/paylaşım),
cast, DeArrow/SponsorBlock, **"Sonraki Videoyu Otomatik Oynat" satırı** (ürün yasakladı).

## Üç dikiş (elle yazılan tek yer)

1. **İçerik yolu**: Flow oynatıcıya `Video` verir; biz **kapıdan geçmiş** `StreamSources` veririz
   (`GatedContentSource`, ADR-0001). Oynatıcı nesnesi ve veri sınıfı uyarlanır, ekran kopya kalır.
2. **Bütçe rozeti** (`78 dk`) alt barda — Flow'da yok, ürünümüz.
3. **Ret kartı** (`DenyReason` → Türkçe tek cümle) — Flow'da yok.

`PlayerView` interop kuralları korunur: `factory` bir kez (`remember`), `update` yalnız `player`,
`onDispose` oynatmayı **durdurur** (ürün kararı: arka planda ses yok).

## Kabul

- [ ] Ekran, `flow-player-settings.png` ile yan yana konunca **ayırt edilemez** (kendi gözünle bak)
- [ ] Yukarıdaki A–D dosyaları kopyalandı, başlıklarında kaynak+lisans var, `ATTRIBUTION.md` güncel
- [ ] E'deki hiçbir dosya kopyalanmadı (özellikle otomatik oynatma satırı)
- [ ] Jestler Flow'la aynı: dikey parlaklık/ses, yatay sar, sol/sağ çift dokunma ±10 sn, orta çift oynat/duraklat
- [ ] Regresyon: DASH merge oynuyor · bütçe durduruyor · kanal çıkarılınca 1 sn içinde ret
- [ ] Raporunda "baktığım Flow dosyaları → kopyaladım / çıkardım" listesi
