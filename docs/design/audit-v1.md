# UI denetimi v1 — durum, boşluklar, kanıt

Kapsam: mevcut Compose arayüzü (Flow kopyası üzerine), `minSdk 26 / target 36`, 4–15 yaş hedefi.
Her satır bir **duruş** taşır: `GÖZLENDİ` (kodda/cihazda görüldü) · `ÖNERİ` (henüz yapılmadı) ·
`YOK` (doğrulanamadı) · `GEÇERSİZ` (bu ürüne uygulanmaz).

## 1. Bileşim ve gezinme modeli — GÖZLENDİ

| | Bugün |
|---|---|
Yığın | Tek Activity, Compose; `EytbRoot` içinde `Screen` sealed interface (Tab · ChannelVideos · Player · PlaylistDetail · Profiles · Search · Gate) |
Gezinme | 5 sabit sekme (İzle · Kanallar · Geçmiş · Listeler · Ebeveyn), alt çubuk |
Geri | 2 `BackHandler`: `EytbChrome` (sekme kökü) ve `FlowBottomSheet` (sayfa kapatma) |
Yön | Dikey: liste · Yatay ≥600dp: 3 sütun ızgara (ticket 34) |
Durum koruma | `configChanges` manifest'te — döndürmede Activity yeniden yaratılmıyor |

**Neden bu model:** tek Activity + Compose, geri davranışını tek yerde tutmayı ve oynatıcı
yüzeyini (`PlayerView`) yeniden yaratmamayı sağlıyor. Bedeli: `configChanges` ile döndürme
"çözülüyor", **çoklu pencere/yeniden boyutlandırma** ve **süreç ölümü** ayrı ayrı ele alınmalı.

## 2. Erişilebilirlik — bulgular

### 2.1 Dokunma hedefi: oynatıcı düğmeleri 32 dp — **DÜZELTİLDİ** (ticket 39, cihazda ölçüldü)

Eski durum: `EytbPlayerScreen.kt` → `pillHeight = 32.dp`, `pillsRowMinHeight = 40.dp`;
`PlayerIconButton.kt` bunu **bilerek** yapmıştı (*"IconButton reserves a 48dp minimum
interactive size, which would grow a 28dp pill's slot"*) — yani `FilledIconButton` seçilmiş ki
48 dp tabanı uygulanmasın. Gerekçe doğruydu (komşular kaymasın), sonuç yanlıştı (hedef yarı
yarıya).

Bugün: `PlayerTouchTarget` sarmalayıcısı — görsel yüzey `buttonSize` (32 dp), **dokunma
kutusu** `requiredHeightIn(48.dp)` + `requiredWidthIn(min = 48.dp)`, yerleşim kutusu hâlâ
32 dp (slot'u taşır, komşu kaymaz). `required*` şart; `sizeIn` 32 dp kısıtına geri kırpılıyordu.
`pillsRowMinHeight` 40 → 48, satır `zIndex(3f)` ile şerit jestinin üstünde.

Cihazda (`uiautomator`, 411 dpi, 1 dp = 2.57 px): Tam ekran düğümü `[947,2151][1070,2274]`
= 123×123 px = **47.9×47.9 dp**; üst bar düğmeleri de 123×123 px; süre ve kalite hapları
48 dp. Taşan bant tıklanabilir: `(953, 2264)` noktası tam ekranı açtı.

### 2.2 Etiketsiz ikon düğmeleri — ÖNERİ

Blok bazlı tarama (`contentDescription` blok içinde yok):

```
FlowSheetHeader.kt   : 2 IconButton, ikisi de etiketsiz görünüyor
FlowSearchField.kt   : 1 (arama alanı temizleme/kapatma)
VideoPlayerTopBar.kt : 1/2
PlayerIconButton.kt  : parametre olarak alıyor; çağrı yerlerinde boş geçilebiliyor
```

TalkBack bunları "düğme" diye okur. Doğrulama **cihazda TalkBack ile** yapılmalı (statik tarama
kanıt değil, yalnız işaret).

### 2.3 Yazı ölçeği — GÖZLENDİ (iyi)

`sp` 43 kullanım · `fontSize = x.dp` **0**. Yani sistem yazı boyutu büyütmesi metni büyütüyor.
**Ama** sabit yükseklikler (pill 32, satır 40) %200 yazı ölçeğinde **kırpabilir** — cihazda
ölçülmedi (`YOK`).

### 2.4 Renk bağımsızlığı — ÖNERİ

`CANLI` rozeti yalnız **kırmızı** ile anlatılıyor; renk körlüğünde ayırt edilemez. Rozete metin
(`CANLI` yazısı zaten var) yeterli — ama "canlı" durumu başka yerde yalnız renkle veriliyorsa
düzeltilmeli. Tarama: kırmızı rozet dışında renk-only durum yok gibi; **doğrulanmadı**.

## 3. Sistem UI ve girdi

| Konu | Durum |
|---|---|
Edge-to-edge | `enableEdgeToEdge` **çağrılmıyor**; 25 inset kullanımı var. target 36'da sistem zaten edge-to-edge uygular → insetlerin her ekranda tam olduğu **doğrulanmalı** (GÖZLENDİ: kodda inset var · YOK: ekran ekran kanıt) |
IME (arama) | `imePadding` kullanımı var; arama alanı klavye açıkken görünür kalıyor mu → YOK |
Predictive Back | **Yok.** Yalnız `BackHandler` (target 36'da activity 1.11 ile kullanımdan kalkıyor). `androidx.navigationevent` kullanılmıyor → geri hareketinde **animasyon çıkmıyor** |
Çoklu pencere / katlanabilir | Sütun kuralı genişliğe bağlı (34) — iyi. Ama `configChanges` yeniden yaratmayı engellediği için pane geçişleri `LocalConfiguration` üzerinden izlenmeli: **YOK** |
Donanım klavyesi | GEÇERSİZ (hedef cihaz dokunmatik; tablet olsa da odak sırası testi yapılmadı) |

## 4. Durum modeli — yükleniyor / boş / hata / kullanılamıyor

| Yüzey | Yükleniyor | Boş | Hata | Kullanılamıyor |
|---|---|---|---|---|
Feed | var | var | **sessiz** | çevrimdışı: son liste + tek satır uyarı (var) |
Kanal sayfası | var | var | tek satır hata (36'da eklendi) | canlı sekmesi dürüst boş |
Oynatıcı | var | — | **SESSİZ** — `onPlayerError` kullanıcıya hiçbir şey göstermiyor | canlı bitince "Yayın sona erdi" (var) |
Arama | var | var | var (`IndexStatus.incompleteChannels`) | — |
İndirilenler | var | var | satır hatası (Türkçe, #4'te eklendi) | kanal çıkınca gizlenir |

**En önemli boşluk: oynatıcı hatası sessiz.** Video açılmazsa çocuk boş/siyah ekrana bakıyor ve
hiçbir şey öğrenmiyor. Bu bir *durum* boşluğu, bir *stil* değil.

## 5. Doğrulanması gerekenler (kanıt yok)

- TalkBack ile etiketsiz düğme taraması (cihaz)
- %200 yazı ölçeğinde oynatıcı ve alt çubuk kırpılması (cihaz)
- Klavye açıkken arama alanı ve sonuç listesi (cihaz)
- Çoklu pencerede ızgara sütun sayısı (cihaz/emülatör)
- Kontrast: `#E8834F` bölüm etiketi / `#1D1D1D` zemin ≈ 6.4:1 (hesaplandı) — **ölçüldü sayılır**, ama `#303030` kart üzerinde ikincil metin ölçülmedi

## 6. Öneri sırası (ticket'lar)

1. **39** — oynatıcı dokunma hedefleri 48 dp (görsel 32 kalır, hedef büyür)
2. **40** — oynatıcı hatasını görünür kıl (sessiz hata = en yüksek kullanıcı etkisi)
3. **41** — TalkBack etiketleri + %200 yazı ölçeği turu
4. **42** — Predictive Back (`androidx.navigationevent`)
