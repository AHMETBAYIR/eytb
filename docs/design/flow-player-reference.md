# Oynatıcı + Oynatıcı Ayarları — Flow referansı

Ürün sahibi hedefi: **birebir bu ekranlar.** Referans görüntü:
[`reference/flow-player-settings.png`](reference/flow-player-settings.png) (Flow, 2026-12-13).

## Ölçülen renkler (görüntüden örneklendi)

| Öğe | Değer |
|---|---|
Sayfa zemini | `#1D1D1D` |
Kart zemini | `#303030` |
Bölüm etiketi | turuncu-somon, ≈ `#E8834F` (ölçülen `#C97F59`, karartma altında) |
Anahtar AÇIK | `#EA3323` |
Oynatıcı kaplaması | siyah @ ~%55; hap/rozet zemini aynı kaplama |

## Oynatıcı yerleşimi (görüntüdeki gibi)

```
┌──────────────────────────────────────────────┐
│ ⌄                                    ⧉  ☾  ⚙ │  üst bar: kapat · cast · uyku · ayarlar
│                                              │
│         ‹|           ▶           |›          │  ortada 64 dp daire oynat, yanda atlama
│                                              │
│  00:07 / 22:37  [ Başlık …  ›]  [FHD]   ⛶   │  alt şerit: süre hapı · başlık çipi · kalite · tam ekran
├──────────────────────────────────────────────┤
│ ▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍▏▍│  bölümlere ayrılmış scrub (kırmızı konum)
└──────────────────────────────────────────────┘
```

- Üst bar ikonları: **kapat (⌄) · cast · uyku zamanlayıcı · ayarlar**. Bizde **cast yok**
  (Cast SDK kapalı kaynak, GPL-3 ile birleşemez — AGENTS invariantı).
- Zaman hapı `geçen / toplam`; **dokununca geçen ↔ kalan** döner (Flow davranışı).
- Başlık çipi `›` ile genişler (açıklama paneli).
- Kalite rozeti (`FHD`) → dokununca kalite menüsü (ticket 28).
- Scrub **bölüm işaretli**: extractor bölüm verirse parçalı, vermezse tek parça.

## Oynatıcı Ayarları sayfası (görüntüdeki gibi)

Alt sayfa (drag handle + başlık + `✕`), **turuncu bölüm etiketleri**, `#303030` kartlar,
her satırda ikon · etiket · sağda değer `›` veya anahtar.

| Bölüm | Satır | Bizde |
|---|---|---|
Video | Kalite `1080p ›` | ✅ ticket 28 |
Oynatma | Oynatma Hızı `Normal ›` | ✅ tüm seviyeler (D7) |
Oynatma | Videoyu döngüye al | ✅ |
Oynatma | Sonraki Videoyu Otomatik Oynat | ❌ **YOK** — ürün otomatik oynatmayı yasakladı (ticket 12); yerine feed'de "Kaldığın yerden" |
Not | `0:07 zamanında not` | ❌ kapsam dışı |
Ses Ayarları | Ses Parçası `Ses Parçası 1 ›` | ◐ yalnız birden fazla ses parçası varsa görünür |
Açıklamalı Altyazılar | altyazı seçimi + "varsayılan açık" | ✅ ticket 16 (tercih **global**, D9) |

## Bu ekran nereden geliyor (kopya manifesti)

Ekranın "Flow gibi" görünmesini sağlayan şey **ayarlar sayfası değil, paylaşılan bileşenler**:

```
FlowSectionHeader  → turuncu bölüm etiketleri (Video / Oynatma / Ses)
FlowRowGroup       → #303030 kart grubu
FlowNavRow         → ikon + etiket + sağda değer ›
FlowSheetHeader    → başlık + ✕
FlowBottomSheet    → drag handle + kabuk
```

Yani kopyalanacak ilk beş dosya bunlar; `PlayerSettingsSheet` onların üstüne oturuyor.
Tam manifest: `.scratch/eytb-v1/issues/30-oynatici-flow-kopyasi.md`.

## Uygulama notu

Bu dosya `docs/briefs/` değil `docs/design/` altında: kararların değil **hedefin** kaynağı.
Ticket 30 (oynatıcı kopyası), 28 (kalite) ve 16 (altyazı) bu dosyayı okur.
