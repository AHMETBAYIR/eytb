# Ticket 38 — yatayda yan ray: cihaz kanıtı

Cihaz: `localhost:5555` (Android 16, `dev.eytb` debug). Tarih: 2026-12-14 05:0x.
Ekran: 1080×2376, yoğunluk 411 dpi → pencere **dikey 420 dp geniş**, **yatay 925 dp geniş**
(sistem çubukları çıktıktan sonra ölçülen içerik alanı ~886 dp).
Profil: `Deniz` (3 kanal, 264 indeksli video). Program penceresi geçici olarak
`00:00–23:59`'a açıldı (cihaz saati 05:0x, pencere 07:00–22:00), **sonra 07:00–22:00'a
geri yazıldı**; döndürme ayarları (`accelerometer_rotation=1`, `user_rotation=0`) ve
`wm size` de geri alındı.

## Eşik — tek yer

`app/src/main/kotlin/dev/eytb/EytbPaneScaffold.kt`:

```kotlin
internal val WidthClassMediumLowerBound: Dp = 600.dp          // WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND
internal fun usesNavigationRail(windowWidth: Dp) = windowWidth >= WidthClassMediumLowerBound
```

Karar **yalnız ölçülen genişliğe** bakıyor (`BoxWithConstraints.maxWidth`), yönelime değil —
`Configuration.orientation` okunmuyor. Izgara da (ticket 34) aynı sabiti kullanıyor, yani
"600" iki yerde ayrışamıyor.

## Ölçümler

| Durum | Pencere genişliği | Gezinme | Kart |
|---|---|---|---|
| Dikey telefon | 420 dp | **alt çubuk**, ray yok | tek sütun liste |
| Yatay telefon | 925 dp | **yan ray** (80 dp), alt çubuk yok | 3 sütun |
| Yatay ama **dar** (çoklu pencere benzetimi: `wm size 1080x1350` + `user_rotation 1` → 1350×1080) | **525 dp** | **alt çubuk** — yön hâlâ yatay | tek sütun |

Son satır ticket'ın asıl iddiası: yatay olmak yetmiyor, **geniş** olmak gerekiyor.

## Ekran görüntüleri

| Dosya | Ne |
|---|---|
| `01-portrait-bottom-bar.png` | Dikey: alt çubuk, beş sekme, `Ebeveyn`'de kilit ikonu, `İzle` aktif pill |
| `02-landscape-rail.png` | **Yatay: solda 80 dp ray** — beş hedef, `labelSmall` etiketler, `İzle` aktif pill, **`Ebeveyn` kilidi ray üzerinde**; içerik 3 sütun, alt çubuk yok |
| `03-portrait-back.png` | Yataydan dikeye dönüş: **aynı ekran, aynı kaydırma konumu** |
| `04-landscape-narrow-bottom-bar.png` | Yatay cihaz, 525 dp geniş pencere: **alt çubuk** (dar → çubuk) |

## Döndürme ve durum korunumu

`uiautomator dump` ile, kaydırma sonrası → döndürme → geri döndürme:

```
dikey (kaydırılmış)        : You Will Only Like Half of This Video · How I Survived Late-Stage Cancer · Dying Is Complicated
yatay (user_rotation 1)    : This Woman Cured Her Cancer… · This Is What a Godlike Civilization… · AI Just Crossed the Terrifying Line…
                             (3 sütun; ilk satır bir satır başına hizalandı — aynı `LazyGridState`, sütun sayısı 1→3)
dikey (user_rotation 0)    : You Will Only Like Half of This Video · How I Survived Late-Stage Cancer · Dying Is Complicated  ← birebir aynı
ikinci kez yatay           : ilk yatayla birebir aynı (deterministik; kayıp değil, satır hizalaması)
```

Aktivite yeniden kurulmadı (`configChanges` + `content()` tek çağrı yerinde): profili seçme
ekranı geri gelmedi, kaydırma konumu döndürme turundan sonra birebir korundu.

## Dokunma hedefi

Ray 80 dp geniş (`EytbMetrics.NavigationRailWidth` = M3 `NavigationRail` konteyner ölçüsü,
ticket'ın istediği 72–80 dp aralığı) ve `NavigationRailItem` öğenin **tam** genişliğini
kaplıyor: 80 × ≥56 dp. `EytbMetrics.TouchTarget` = 48 dp tabanının altına inen bir öğe yok;
"kompakt" yalnızca etiket boyutunda (`labelSmall`) ve dikey yerleşimde.
