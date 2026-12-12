# Görsel dil: dört istemci dilbilgisi, ölçülmüş token'larla

**Durum.** Araştırma notu, 2026-12-12. Kod/build/ADR/.scratch/references değişmedi.
Çerçeve: **"normal bir YouTube istemcisi gibi görünmeli"** — soyut minimalizm değil, tanınabilir
video-istemcisi dilbilgisi. Dördü de o dilbilgisinin içinde; fark üslupta. Navigasyon/ekran
karşılaştırması `yt-clients-ui.md`'de, ekran planı `../design/v1-screens.md`'de; burada yalnız görsel dil.

**Yol kısaltmaları** (`references/` altında): `LT`=`libretube/`, `NP`=`newpipe/`, `FW`=`flow/`, `WZ`=`wizestream/`.

**Dürüstlük notu — A'nın kaynağı.** Korpusta **YouTube uygulamasının kendisi yok**; ölçülemez.
A'nın sayıları, aynı dilbilgisinin korpustaki **tek tam-genişlik 16:9 kart** uygulamasından
(`NP app/src/main/res/layout/list_stream_card_item.xml`) alınıyor; M3'ten gelen kısımlar işaretli.
YouTube'un kendi ölçüleri için `(unverified)` yazıyorum — uydurmuyorum.

## Altı sayı, dört üslup

| Token | A — YouTube gibi | B — LibreTube gibi | C — NewPipe gibi | D — Flow gibi |
|---|---|---|---|---|
| **Satır yüksekliği** | **~290 dp** (hesap)<br>`NP list_stream_card_item.xml:8-9` (12+12 dp) + 16:9 thumb + 2 satır başlık (`:45-58`) + tek satır detay (`:60-87`) | **~103 dp** (hesap: 87 dp thumb + 2×8 dp)<br>`LT layout/video_row.xml:12,20` + `values/style.xml:151` | **96 dp**<br>`NP values/dimens.xml:44` ("2×12 + 70"), `WZ …/dimens.xml:61` | **~255–285 dp** (hesap)<br>`FW …/card/VideoCardStacked.kt:129-169` + `MediaVideoCard.kt:34,47` |
| **Thumbnail** | **tam genişlik, 16:9** = 356×200 dp (360 dp ekranda), 2 dp yan boşluk<br>`NP list_stream_card_item.xml:14-26` | **ekranın %45'i, 16:9** = ~155×87 dp, solda<br>`LT video_row.xml:12,20` | **124×70 dp** sabit, solda, kırpma yok<br>`NP dimens.xml:31-32`, `list_stream_item.xml:15-21` | **tam genişlik − 2×12 dp** = 336×189 dp<br>`FW MediaVideoCard.kt:34` (Inset), `VideoCardStacked.kt:174-182` |
| **Köşe yarıçapı** | **0–12 dp** (YouTube'un kendi değeri unverified; M3 `medium`=12)<br>NP kartta **0** (`list_stream_card_item.xml:14-26`, düz `ImageView`) | **8 dp** thumb + **8 dp** süre hapı + **15 dp** ripple<br>`LT video_row.xml:18,45`, `drawable/rounded_ripple.xml:6-7` | **0** (kırpma yok) — WizeStream aynı layout'a 12 dp ekleyince "modern" oluyor<br>`NP list_stream_item.xml:13-21`; `WZ styles_misc.xml:62-65`, `dimens.xml:47` | **16 dp** (`shapes.large`) thumb, **8 dp** kart, **4 dp** rozet<br>`FW VideoCardStacked.kt:174-182`, `MediaBadges.kt:91` |
| **Tipografi** | başlık **2 satır** `?textAppearanceListItem` (≈16 sp; AppCompat sağlar → unverified) · detay ~12 sp · süre **11 sp caps**<br>`NP list_stream_card_item.xml:45-58,37-40` | başlık 2 satır, **açık sp yok** (~14, tema varsayılanı → unverified) · `views • tarih` · süre **11 sp** · bölüm başlığı **20 sp bold**<br>`LT video_row.xml:102-112,57`, `style.xml:173-180` | başlık **14 sp** 2 satır · kanal **11 sp** · `görüntüleme • tarih` **12 sp** · süre **11 sp caps**<br>`NP dimens.xml:24-28`, `list_stream_item.xml:46,32` | başlık **16/20** (`cardTitle`) · kanal + detay **12/16** `bodySmall` · süre **11 sp SemiBold**<br>`FW Type.kt:160-161,96-103`, `MediaBadges.kt:111-114` |
| **Yatay padding** | metin **8 dp**, görsel **2 dp** (tam kanamalı), dikey **12 dp**<br>`NP list_stream_card_item.xml:8-9,18-19,49-50` | **8 dp** satır (yoğun), ripple 15 dp<br>`LT style.xml:151`, `rounded_ripple.xml:7` | **12 dp** her yerde<br>`NP dimens.xml:46` | **12 dp** satır + **12 dp** içerik (hizalı), dikey 8 dp<br>`FW MediaVideoCard.kt:34,41`; `MediaRow.kt:31-33` (16/10/14) |
| **İkon** | **24 dp** (NP vektörleri, el çizimi)<br>`NP drawable/ic_more_vert.xml:2-3` | **24 dp**, `?colorControlNormal` tint<br>`LT drawable/ic_download.xml:2-3` | **24 dp**; oynatıcıda 35–60 dp metin/düğme<br>`NP drawable/ic_more_vert.xml:2-3`, `layout/player.xml:195-221,568-576` | **24 dp** liste, **20 dp** satır aksiyonu (`Icons.Outlined` baskın: 686 vs 334 Rounded)<br>`FW MediaRow.kt:35` |

> Not: dört istemci de **24 dp ikon** ve **11 sp süre rozeti** kullanıyor; fark ikonda değil, geometride.

## Üslupların geri kalanı

**A — YouTube gibi.** Zemin `background`, kart yok, görsel tam kanamalı; chrome `surfaceContainer`,
alt navigasyon (M3 `NavigationBar`; ölçülebilir en yakın M3 alt bar **64 dp**, gösterge **44×28 dp**
`secondaryContainer` — `WZ values/styles.xml:561-567`, `dimens.xml:165`). Dinamik renk **açık**
(`WZ values/settings_keys.xml:329-331` → `ThemeHelper.java:77-80`; `LT ThemeHelper.kt:27-33`).
Ayırıcı yok, 12 dp dikey ritim. *Çocuğa:* "Bu YouTube — aynı şey, sadece izinli kanallar."

**B — LibreTube gibi.** Tonlu ve yuvarlak: 8 dp ripple/thumb, vurgu `primaryContainer` tonal düğme
(`LT values/themes.xml:21`), M3 **Expressive** tabanı (`themes.xml:3`), `MotionScheme.expressive()`
(`FW Theme.kt:195`), ızgaraya açılabilir (**1 → 2 → 3 sütun**: `LT values/dimens.xml:3`,
`values-large/dimens.xml:3`, `values-xlarge/dimens.xml:3`), bölüm başlıkları 20 sp bold
(`LT style.xml:173-180`), kart elevation **0** (`LT video_row.xml:46`), alt barda etiket yalnız
seçili sekmede (`LT layout/activity_main.xml:38`). *Çocuğa:* "Renkli, yumuşak, dokunması eğlenceli."

**C — NewPipe gibi.** Minimum chrome: `Theme.AppCompat.DayNight`, **3 tema**, **dinamik renk yok**
(`NP values/styles.xml:17,26-87`; kodda tek `DynamicColors` yok). Zemin `#EEEEEE` / `#222222` /
`#000000` (`NP colors.xml:13,28,44`), vurgu kırmızı `#e53935` (`colors_services.xml:4`); app bar
`?attr/actionBarSize`, gölge elevation değil **1 dp gradyan çizgi** (`NP drawable/toolbar_shadow_light.xml:2-6`).
*Çocuğa:* "Sadece liste — ne varsa o."

**D — Flow gibi.** Kart tabanlı ve cömert: içerik `background` üstünde, app bar düz
(`FW FlowTopBarDefaults.kt:16-17,32-38`), başlık `titleLarge` bold (`:41`), alt bar `surface`
(`FlowNavigationBar.kt:43-45`), sıcak palet hazır (**"Cream Paper"**, `FlowPalettes.kt:717-719`),
dinamik renk **opt-in** (`Theme.kt:219-226`; varsayılan `SYSTEM`, `LocalDataManager.kt:177`).
*Çocuğa:* "Kartlar hâlinde, ferah, bir şeyi seçmek kolay."

## Feed satırında hangi metadata var?

| Alan | A YouTube | B LibreTube | C NewPipe | D Flow | **v1 önerim** |
|---|---|---|---|---|---|
| Görüntüleme | var ("12 B görüntüleme") | var (`TextUtils.kt:139-146`) | **var** ("10M views") (`list_stream_item.xml:81`) | var (`VideoCardRow.kt:84-100`) | **hayır** — sosyal kanıt sinyali, ebeveyn denetimli üründe gereksiz |
| Göreli tarih | var ("3 gün önce") | var, `" • "` ayraçlı (`TextUtils.kt:26,143-145`) | **var** ("2 years ago") (`list_stream_item.xml:81`) | var (`VideoMetadataLine.kt:47-56`) | **evet** ("3 gün önce") |
| Süre rozeti | var, sağ-alt, 11 sp | var, 11 sp, 8 dp köşe (`video_row.xml:45,57`) | var, 11 sp caps (`list_stream_item.xml:29-38`) | var, 11 sp SemiBold, %72 scrim (`MediaBadges.kt:37`) | **evet**, `contentDescription`'a dahil |
| İzleme ilerlemesi | var | var, **4 dp**, `?colorPrimaryDark` (`LT style.xml:107-114`) | var, **4 dp** (`list_stream_item.xml:83-92`) | var, **3 dp** `primary` (%40 ray) (`WatchProgressIndicators.kt:14-15`) | **evet** — "kaldığın yer" bütçeden önce gelir |
| Kanal adı | var | var, ayrı satır (`video_row.xml:102-112,161-189`) | var, ayrı satır (`list_stream_item.xml:55-67`) | var, ayrı satır (`VideoCardRow.kt:73-82`) | **evet** (tek satır, ellipsis) |
| Kanal avatarı | var | **var**, 27 dp (`video_row.xml:175,182`) | **yok** | **var**, 40 dp (`MediaVideoCard.kt:39`) | **hayır** — 5–10 kanallık allowlist'te kimlik zaten belli |

> Düzeltme: "NewPipe'ta görüntüleme/tarih yok" doğru değil — kompakt satırda
> `"2 years ago • 10M views"` var (`NP list_stream_item.xml:69-81`). NewPipe'ın **eksik** olanı avatar:
> WizeStream bunu ekleyip 12 dp köşe verince liste "yeni" okunuyor (`WZ list_stream_item.xml:93-175`).
> `v1-screens.md:57` zaten kanal + süre + ilerleme diyor; bu tablo yalnız **tarih ekleme** ve
> **görüntüleme/avatar çıkarma** kararını netleştiriyor.

## Oynatıcı kontrol katmanı — dört üslup, birer cümle

**A — YouTube gibi:** Alt kenarda **2 dp** bar ve sağda **14 sp bold** `1:23 / 12:40`; ±10 sn yalnız
çift dokunuşta (görünür düğme yok, YouTube'un kendi seçimi — unverified), hız dişli menüsünde;
3 sn sonra kaybolur. Ölçülebilir dayanak: `LT …/layout/exo_styled_player_control_view.xml:322`
(`bar_height="2dp"`, scrubber 12/16 dp `:325-326`), süre `LT style.xml:116-126`, gizlenme
`LT CustomExoPlayerView.kt:1476`.

**B — LibreTube gibi:** Üç katman: üstte **18 sp** tek satır başlık, ortada **42 dp** dairelerde
±10 sn (ok + üstüne yazılmış saniye), altta 2 dp bar + 14 sp bold süre; hız yalnız alttan açılan
sheet'te (`LT playback_bottom_sheet.xml:39-59`); **2 sn** sonra kaybolur (`CustomExoPlayerView.kt:1476`),
scrubber rengi `colorSecondary` (`exo…control_view.xml:324`).

**C — NewPipe gibi:** Kalın ve yazı ağırlıklı: **60 dp** oynat/duraklat, üst barda **35 dp** metin
düğmeleri `720p` ve `1x` (hız tek dokunuşta, menüde), AppCompat seekbar (ince ray, büyük thumb),
süre beyaz **12–14 sp**, gizlenme **2000 ms** (d-pad 7000 ms, animasyon 300 ms) —
`NP layout/player.xml:568-576,195-221,489-499`; `VideoPlayerUi.java:102-104`.

**D — Flow gibi:** Yüzen hap: oynat **62 dp** (ikon 54), ±10 sn **48 dp / 36 dp**, scrub **3 dp**
kalınlık 2 dp köşe, süre `labelSmall` **11 sp** ve hapa dokununca geçen↔kalan döner; hız basılı
tutup kaydırarak (`HoldSpeedSlide.kt:11-16`); **3 sn** sonra kaybolur, alt bar %72 scrim —
`FW PlayerTransportControls.kt:49-53`, `PlayerSeekbarRow.kt:87-88`, `PlayerBottomBar.kt:167-178`,
`PlayerControlsAutoHideEffects.kt:9`.

## Karar

**v1 için B ve D'nin ortası değil, tek bir taban:** görsel dil **D (Flow üslubu)**, çünkü
(1) çocuk için "kart = seçilebilir şey" en hızlı okunan biçim; (2) 16 dp köşe + 12 dp iç boşluk
"dizgi hatası" hissini tek başına siliyor (WizeStream'in 12 dp deneyi bunun kanıtı); (3) D'nin bütün
sayıları 842 dosyalık bir üründe yürüyor. **Metadata'da YouTube'a yaklaş:** tarih + süre + ilerleme
var, görüntüleme ve avatar yok (yukarıdaki tablo). **Renk:** A'nın dinamik rengi yalnız vurgu olarak
(`primary` = ilerleme + kalan süre), yüzeyler `background` — D'nin sıcak (Cream) paleti varsayılan.
**Oynatıcı:** D'nin hapı + A'nın 2 dp barı; ±10 sn görünür düğme olarak kalsın (çocuk jesti keşfetmez).
