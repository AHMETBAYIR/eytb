# eytb v1 — 5 ekranın tasarımı

Bu doküman, üç araştırma raporunun sentezidir ve uygulanacak kararları taşır:
`yt-clients-ui.md` (yapı), `yt-clients-features.md` (özellik seti),
`yt-clients-ux-sentiment.md` (kullanıcıların gerçekte ne dediği).

Kapsam: **5 ekran** (spec'teki hedef). Her karar bir kaynağa bağlı.

## 0. İlke: bu bir çocuk uygulaması gibi **görünmez**

eytb, normal ve iyi tasarlanmış bir video istemcisi gibi görünür. Ebeveyn denetimi bir
**görsel tema değil, bir kapıdır**: ayrı bir "çocuk modu" estetiği, maskot, illüstrasyon,
oyunsu palet, dev ikon veya dev metin yok. Bir yetişkin uygulamayı rahatça kullanabilmeli.

Çocuk bağlamının gerçekten değiştirdiği dört şey:

1. **Otomatik oynatma yok** — sıradaki video kendiliğinden başlamaz.
2. **Süre bittiğinde metin anlaşılır ve azarlamaz** — "Bugünlük süren doldu. Yarın 07:00'de
   yeniden açılır." Ne kırmızı, ne ünlem, ne "yasak".
3. **Dil okuma seviyesine uygun** — kısa cümle, geniş zaman, jargon yok.
4. **Geri dönüşü olan akışlar** — yanlışlıkla bir şey bozulmaz; silme ve çıkarma onay ister.

Yoğunluk ve tipografi **normal istemci standardı**: 48 dp dokunma hedefi, normal satır
yükseklikleri, iki satır başlık. "Çocuk için büyüt" yok (ürün sahibi kararı).

**Görsel dilbilgisi:** uygulama **tanınabilir bir YouTube istemcisi** gibi görünür — tek
sütun feed, 16:9 thumbnail, altında başlık + "kanal · görüntüleme · tarih", alt navigasyon,
alışıldık oynatıcı kontrolleri. Deneysel/minimal/monokrom bir arayüz **hedeflenmiyor**.
Seçilecek dört üslup, dört gerçek istemcinin ölçülmüş görünümüdür (YouTube / LibreTube /
NewPipe / Flow); ayrıntı `docs/research/ui-variant-design-languages.md`.

## 1. Navigasyon: sekmeler, kayıp değil

**Karar:** Alt sekme çubuğu, iki üst düzey hedef — **İzle** ve **Ebeveyn** — ve her
sekmenin kendi geri yığını.

**Gerekçe:** LibreTube'ın sekme sözleşmesi (`MainActivity.kt:195-231`): `popUpTo(start){saveState}`
+ `restoreState`, sekmeye tekrar dokunmak yeniden gitmek yerine başa kaydırır. "Neredeyim"
sorununu kökten çözer; bizim 5 ekranımız birebir oturur.

**Kaçınılan:** 5 bölümlü ana ekran (LibreTube), çekmece menü, 10 ayar grubu.
Bizde ayar **tek ekran** ve ebeveyn modunun arkasında.

## 2. Çocuk ekranı: allowlist feed'i, tazelik şeridiyle

**Karar:** Tek yüzey — allowlist kanallarının son videoları. En üstte
**"Son güncelleme: 12 dk önce"** şeridi ve varsa **"Yeni videolar"** düğmesi.

**Gerekçe:** NewPipe'ın tazelik şeridi (`strings.xml:714` `feed_oldest_subscription_update`,
`:718` `feed_new_items`) doğrulandı. Allowlist feed'i trending'den **daha iyi** bir ana ekran;
bunu ekranda söylemek, çocuğun "yeni bir şey var mı" sorusunu cevaplar ve sonsuz kaydırmayı
gereksiz kılar.

**Kaçınılan:** trending/kiosk (tanımı gereği allowlist dışı), otomatik oynatma zinciri
(bütçeyi karar verilmeden harcar, kanallar arası zincir = bypass), abonelik keşfi.

**Feed satırı:** küçük thumbnail (16:9), **iki satır** başlık, kanal adı, süre rozeti,
izlenme ilerleme çubuğu. Yoğunluk: **normal istemci yoğunluğu** — satır ~64—72 dp,
dokunma hedefi 48 dp (genel kural; çocuk için büyütülmüş hedef **yok**, ürün sahibi
reddetti), iki satır başlık.

## 3. Oynatıcı: sessiz ve tek kararlı

**Karar:** Media3 `PlayerView` + `MediaController`; çift dokunma ±10 sn; kontrol paneli
3 saniyede kaybolur; **oynatma hızı VAR** (ürün sahibi istedi — istemcilerdeki gibi,
oynatıcıdan tek dokunuşla erişilir). **Altyazı da VAR** (ticket 16 · D9): varsayılan
**kapalı**, tek dokunuşla açılır, parça seçimi Flow'un `Oynatıcı Ayarları` sayfasında;
"varsayılan açık" tercihi ebeveyn → Görünüm. Kalite menüsü ticket 28/30 ile geldi ama
**tek satır** (oynatıcı tek `Representation` taşıyor).

**Gerekçe:** Sentiment raporunun en net bulgusu — kullanıcılar "reklamsız" diye övmüyor,
**"hiç fark etmiyorum"** diye övüyor. Bizim kapımız tap ile oynatma arasına bir karar
sokuyor; o karar, yerine geçtiği çıkarma kadar **sessiz** olmalı.

**Ekranda kalıcı tek bilgi:** kalan süre rozeti (`21 dk kaldı`). Kalan süre, oynatma
sırasında bir kez değişen tek şey olmalı — yanıp sönen sayaç değil.

## 4. Duruş ekranı: azarlamayan, tek cümle, gerekçeli

**Karar:** Oynatma bittiğinde tam ekran değil, oynatıcının üstünde bir kart:
**ne oldu** + **ne zaman devam eder** + tek düğme ("Tamam"). Ses yok, kırmızı yok, ikon yok.

Gerekçe metinleri (kullanıcıya gösterilecek):

| `DenyReason` | Ekranda |
|---|---|
`BUDGET_EXHAUSTED` | "Bugünlük izleme süren doldu. Yarın 07:00'de yeniden açılır." |
`CHANNEL_BUDGET` | "Bu kanal için günlük süren doldu. Yarın 07:00'de yine izleyebilirsin." — **hangi sınır** olduğunu söyler (toplam mı, kanal tavanı mı) |
`OUTSIDE_SCHEDULE` | "Şu an izleme saati değil. Bugün 07:00–22:00 arasında izleyebilirsin." |
`CHANNEL_NOT_ALLOWED` | "Bu video artık izinli listede değil." |
`NO_BUDGET_CONFIGURED` / `NO_SCHEDULE_CONFIGURED` | "Kurulum tamamlanmamış. Bir ebeveynin ayarları açması gerekiyor." |
`UNDECIDABLE` | "Şu an karar veremedim. Birazdan tekrar dene." |

**Gerekçe:** Rakiplerin en çok tekrar eden hatası burada — NewPipe
`player_http_403`: *"HTTP error 403 received from server while playing, likely caused by
streaming URL expiration or an IP ban"* (`strings.xml:897`), LibreTube jenerik
`unknown_error`: *"Network error."* (`strings.xml:34`). İkisi de **extractor'ın dili**.
Bizim retlerimiz ise **karar** — ve karar anlatılabilir. Teknik ayrıntı logcat'e, kullanıcıya
tek cümle.

**Ayrım korunur:** `Refused(DenyReason)` (karar) ≠ `Unavailable` (403/410, codec, bozuk
manifest) ≠ `NetworkUnavailable`. Ret asla ağ hatası gibi görünmez; ağ hatası asla ret gibi
görünmez.

## 5. Ebeveyn ekranı: dört bölüm, tek sayfa

PIN'in arkasında. Sıra, velinin gerçek iş sırasına göre:

1. **Kanallar** — ekle (handle/URL yapıştır **veya** adla ara), avatar + ad, çıkar.
   Her satırda **tavan** alanı (ticket 24): "bu kanaldan günde en fazla kaç dakika".
   Boş = tavan yok, `0` = o kanal bugün hiç açılmaz; tavan toplam günlük süreden bağımsızdır.
2. **Süre** — günlük dakika (kaydırıcı + sayı) ve program penceresi (başlangıç/bitiş).
3. **Bugün** — kalan bütçe, tüketilen süre. (İleride: haftalık grafik — Flow'un
   `WatchTimeCard`'ı şekil olarak iyi, mekanizması değil.)
4. **Kilitle** — ebeveyn modunu hemen kapat.

**Kaçınılan:** Flow'un `TimesUpScreen`'i — "İzlemeye devam et" tek dokunuşla +15 dk veriyor,
**sıfır kimlik doğrulama** (`TimesUpScreen.kt:78-83` → `guard.extend()`). Onur sistemi;
bizim ürünümüzde bu bir hata. Bizde süre uzatmak = PIN + Süre bölümü.

## 6. İlk açılış: üç adım, atlanamaz

1. **PIN belirle** (6 hane, tekrar) — ekranda: *"PIN uygulamayı korur, cihazı değil."*
2. **Kanal ekle** — en az bir kanal olmadan devam yok.
3. **Süre ver** — varsayılan 120 dk / 07:00–22:00 önerilir, veli değiştirebilir.

**Gerekçe:** Rakiplerin hiçbirinde onboarding yok (5/5); ilk açılışta boş bir ana ekran
görüyorlar. Bizde boş allowlist = hiçbir şey izlenemez, bu doğru ama **açıklanmalı**.

## 7. Erişilebilirlik: ucuz olan, atlanmaz

- Her thumbnail ve düğmede `contentDescription`; **süre rozeti metne dahil** ("Me at the zoo, 19 saniye").
- Dokunma hedefi ≥ 48 dp, feed satırı ≥ 72 dp.
- `fontScale` 2.0'da düzen kırılmamalı — tek satır başlık kesilmemeli, satır yüksekliği büyümeli.
- Altyazı: v1'de varsayılan **kapalı** ama ayar tek dokunuş (SONRA: varsayılan açık seçeneği).

## 8. Türkçe: arayüz dili Türkçe, çeviri borcu yok

Arayüz metinleri doğrudan Türkçe yazılır (çeviri katmanı yok). `TurkishFold` aramada
`ı↔i` sorununu çözdüğü gibi, metinlerde de `İ/ı` doğru kullanılmalı — "izleme saati",
"PIN'i" (kesme işareti), "07:00'de".

## 9. Yapılmayacaklar (bu dokümanın en kesin kısmı)

Autoplay/kuyruk · yorumlar/canlı sohbet · trending · çocuk modunda kanal arama + abone ol ·
yeni video bildirimi · SponsorBlock · DeArrow · Google hesabı · uygulama sabitleme/kiosk ·
tarayıcı taklidi. Her biri bir değişmezi bozuyor; gerekçeler `AGENTS.md` ve ADR'lerde.

**Düzeltme (ticket 21, `docs/briefs/21.md` §7.1):** "kuyruk" bu listeden **çıktı** — ama
yalnız *elle başlatılan liste kuyruğu* için. `spec.md:35` ve ADR-0005:65 listelerde kuyruğu
istiyor; yukarıdaki yasak **otomatik zincir** içindi (feed, ilgili videolar, liste sonu
kendiliğinden devam etmez). Kuyruk yalnız "Tümünü oynat" / liste öğesine dokunma ile başlar ve
kapıdan geçer (ADR-0001).

## Açık karar

**İlgili videolar:** kapı zaten yalnızca allowlist kanallarını geçiriyor
(`GatedContentSource.kt:79-80`, test: `ilgili videolar allowlist disina cikmaz`). Araştırma
"v1'de hiç gösterme" diyor ama o öneri *filtrelenmemiş* raylar için. Tek kanallı bir
allowlist'te filtrelenmiş ray, o kanalın diğer videolarını gösterir — faydalı olabilir.
**Karar bekliyor:** göster (filtreli) veya gizle.

---

## Ek: oynatıcı ekranı (şu an neden kötü, nasıl olacak)

**Bugünkü durum** (`EytbRoot.kt`, ~124 satır): ham `PlayerView` (varsayılan ExoPlayer kontrolü),
üstüne serbestçe duran `Button("Geri")` + `OutlinedButton("Yenile")`, ve ekranın altında
**tanı amaçlı** bir metin: `"kaynak: DASH (ses+video ayrı, merge)"`.

Bu bir **kanıt iskelesi**, tasarım değil. Amaç "kod çözücü çalışıyor mu" idi; çalıştı.
Karşılaştırma ölçülebilir: LibreTube'un oynatıcı paketi 2.300 satır, Flow'un 39.204 satır,
bizim oynatıcı ekranı dâhil toplam 124 satır. Farkı **kapıya** harcadık, oynatıcıya değil.
Ama ekran kötü görünüyorsa çocuk için kötü görünüyor — düzeltilecek.

### Hedef: sessiz, tek katman, 3 saniyede kayan

| Öğe | Kural |
|---|---|
**Yüzey** | Tam ekran, siyah, sistem çubukları gizli (immersive). Video 16:9, letterbox, `resizeMode = fit` |
**Dokunma** | Bir kez dokun → kontrol katmanı açılır/kapanır. 3 sn dokunulmazsa kendiliğinden kaybolur |
**Kontrol katmanı** | Üstte: ← geri + başlık (tek satır, ellipsis). Ortada: 10 sn geri, oynat/duraklat, 10 sn ileri. Altta: ince scrub çubuğu + geçen/kalan süre |
**Kalan süre** | Scrub'ın sağında ayrı bir rozet: `21 dk kaldı` — **günlük bütçe**'den, videodan değil |
**Yükleniyor** | Ortada ince halka; buffer'da kontrol katmanı zorla açık kalmaz |
**Hata** | Ortada kart: tek cümle + tek düğme ("Tekrar dene"). Ham hata metni yok |
**Ret** | Aynı kart ama düğme "Tamam"; gerekçe `DenyReason` → Türkçe cümle (§4 tablosu) |
**Kaldırılacak** | `"kaynak: DASH …"` tanı metni. Serbest duran "Geri"/"Yenile" düğmeleri. Varsayılan ExoPlayer kontrolü |
**Yapılmayacak** | PiP, **otomatik** kuyruk (feed/ilgili video zinciri), reklam engelleyici katman (reklam zaten oynatıcıya enjekte edilmiyor — AGENTS) |
**Yapıldı (sonradan)** | **Hız** — tek dokunuş, alt bar üstünde (ticket 16/30) · **kalite + altyazı menüsü** — Flow'un `Oynatıcı Ayarları` kopyası (ticket 30; altyazı veri yolu ticket 16) · **jest katmanı** — dikey parlaklık/ses, yatay sar (ticket 30) · **liste kuyruğu** — yalnız elle başlatılır, üst barda "listeye ekle", atlanan öğe için bloklamayan "atlandı" şeridi (ticket 21) · **ekran açık** — yalnız oynarken/tamponlarken (ticket 16)

### Nasıl

`PlayerView` kalsın ama `useController = false` — kontrolleri Compose'da biz çizelim, böylece
tema, tipografi ve kalan-süre rozeti aynı dilde olur. `AndroidView`'un `update`'inde yalnızca
`player` bağlanır; katman `AnimatedVisibility` + `LaunchedEffect(visible)` ile 3 sn sonra kapanır.
Tahmini büyüklük: **250–350 satır** — yani 124'ten 3 katı, LibreTube'un 2.300'ünün sekizde biri.

## Seçilen üslup: **D — Flow** (ekranlar + oynatıcı)

Ürün sahibi seçti: sekmeler, sayfalar ve oynatıcı **Flow üslubunda**. Token'lar
`docs/research/ui-variant-design-languages.md`'den, ölçülmüş hâliyle.

### Feed satırı
| Token | Değer | Kaynak |
|---|---|---|
Thumbnail | **tam genişlik − 2×12 dp**, 16:9 (336×189 dp) | `FW MediaVideoCard.kt:34,41` |
Köşe yarıçapı | **16 dp** | `FW VideoCardStacked.kt:174-182` |
Satır yüksekliği | ~270 dp | aynı yer |
Yatay padding | **12 dp**, görsel ve metin hizalı | `FW MediaRow.kt:31-33` |
Dikey padding | 8 dp | aynı yer |
Başlık | **16 sp**, 2 satır (cardTitle) | `FW Type.kt:160-161` |
Kanal/detay | 12 sp (bodySmall) | `FW Type.kt:96-103` |
Süre rozeti | **11 sp SemiBold**, %72 scrim, 4 dp köşe | `FW MediaBadges.kt:37,91,111-114` |
İzleme ilerlemesi | **3 dp**, `primary` | `FW WatchProgressIndicators.kt:14-15` |
İkon | 24 dp (liste), 20 dp (satır aksiyonu) | `FW MediaRow.kt:35` |

### Chrome (tabler ve sayfalar)
- App bar **düz**, başlık `titleLarge` bold — `FW FlowTopBarDefaults.kt:16-17,32-41`
- Alt navigasyon **`surface`**, yüzen değil — `FW FlowNavigationBar.kt:43-45`
- İçerik `background` üstünde, kart `elevation 0`
- Renk: sıcak palet ("Cream") varsayılan; **dinamik renk opt-in** (`FW Theme.kt:219-226`)

### Oynatıcı
- Yüzen hap: oynat **62 dp** (ikon 54), ±10 sn **48/36 dp** — `FW PlayerTransportControls.kt:49-53`
- Scrub **3 dp**, 2 dp köşe — `FW PlayerSeekbarRow.kt:87-88`
- Süre **11 sp** `labelSmall`; hapa dokununca **geçen ↔ kalan** döner — `FW PlayerBottomBar.kt:167-178`
- Alt bar %72 scrim — `FW PlayerMediaNotification.kt` karşılığı
- Kontrol katmanı **3 sn** sonra kaybolur — `FW PlayerControlsAutoHideEffects.kt:9`

### İki bilinçli sapma (Flow'a uymuyoruz)

1. **Hız gizli jestte değil, görünen `1×` hapında.** Flow basılı tutup kaydırmayı kullanıyor; çocuk bu jesti keşfetmez.
   Ürün sahibi hızı istedi; ölçüm: görünür hap = **2 dokunuş** (Flow 2 ama yalnız jest açıksa; NewPipe 3, LibreTube 4).
2. **±10 sn hem görünür düğme hem çift dokunma.** Çocuk-HCI'nın dediği "çift dokunma **tek** yol olmasın"dır;
   jest yasak değildir — çocuk çift dokunmayı keşfeder. İkisi birlikte: sol üçte bir = 10 sn geri,
   sağ üçte bir = 10 sn ileri, orta = oynat/duraklat; ayrıca hapın içinde görünür ±10 sn düğmeleri.
3. Ayrıca **kalan bütçe rozeti** (Flow'da yok, bizim ürünümüz) scrub'ın sağında: `11 dk`.

---
