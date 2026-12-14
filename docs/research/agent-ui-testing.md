# Ajan doğrulaması: koordinat yerine seçici, köprü önce (araştırma + araç önerisi)

**Durum.** Ölçüm notu. Tarih: **2026-12-14**. Cihaz: `adb -s localhost:5555`
(1080×2376 px, fiziksel 450 dpi, override 411 dpi), `dev.eytb` debug build (kurulu, çalışıyor).
Scratch yardımcı: `$TMPDIR/ui.sh` — **repoya girmedi**, bu notun kanıtı. Kod değişikliği yok.

Bu not neyi çürütüyor: "ajan ekran görüntüsüne bakıp koordinata dokunur" varsayımını. Ölçüm
şunu gösteriyor: aynı ekranın **metin** hâli 28 KB XML değil, **987 bayt** JSON olabilir; ve
uygulama zaten 45 op'luk bir köprüye sahip — asıl eksik, ajanın **tıklamaya hiç ihtiyaç
duymadığı** bir kanal.

## 1. Ölçülen maliyet (tahmin değil)

Aynı ekran (İzle feed'i, 82 düğüm, 12 tıklanabilir) üç biçimde okundu:

| Artefakt | Bayt | ~token (karakter/3.5) | Süre | Kaç tur |
|---|---:|---:|---:|---|
| `screencap` PNG (1080×2376) | **76 614** | görsel: sağlayıcıya göre ~1 000–3 400 *(tahmin)* | **408 ms** | 1 tur + görsel bağlam |
| `uiautomator dump` XML (feed) | **28 118** | ~8 030 | **2 050 ms** | 1 tur (ham XML okunursa) |
| `uiautomator dump` XML (profil seçici) | 6 669 | ~1 904 | 2 050 ms | 1 |
| kompakt JSON, **tüm** düğümler | 6 271 | ~1 788 | +60 ms | 1 |
| kompakt JSON, **yalnız eylemli** düğümler | **987** | **~281** | +60 ms | 1 |
| köprü `state.json` (`op dump`) | **3 735** | ~1 066 | **86 ms** | 1 (ve tüm durumu verir) |

Süreler ardışık ölçümler (3× dump: 2056/2044/2052 ms; 2× screencap: 408/407 ms;
köprü dump+`cat`: 86 ms). Yani: **köprü, uiautomator dump'tan 24× hızlı**; eylemli-only JSON,
ham XML'den **28× küçük**. Bir ekran görüntüsü 77 KB'lık bir bağlam parçasıdır ve *sayısal
soruya cevap vermez* — "bütçe 56 mı 47 mi" sorusunun cevabı PNG'de değil `state.json`'da.

## 2. Compose gerçeği: etiket, tıklanabilir düğümde **değil**

Feed'de 82 düğümün 12'si `clickable=true`; bunların **yalnız 2'si kendi `text`'ini taşıyor**
(10'u etiketsiz). Profil seçicide iki tıklanabilir satır da tamamen etiketsiz:

```
[31,321][1049,465]  clickable=true  text=''  cd=''      <- satır (dokunulan şey)
  [175,367][1018,419] clickable=false text='Varsayılan'  <- etiket (çocuk)
```

Somut sonuç, seçici tasarımı için bağlayıcı:

- `//node[@clickable="true" and @text="Varsayılan"]` **hiçbir şey bulmaz**. Metin düğümü
  tıklanabilir değil; tıklanabilir atanın etiketi boş.
- Doğru kural: **metni bul → merkezini hesapla → o noktayı içeren en küçük `clickable`
  düğümü seç → onun merkezine dokun.** (Bu çalışma böyle yapıldı; `ui.sh` bunu uyguluyor.)
- `contentDescription` metni `text` alanında değil `content-desc` alanında gelir; seçici
  ikisini birleştirmeli ("İndirilenler" bu ekranda `text` olarak geldi, a11y düzeltmesinden
  sonra düğmelerin bir kısmı `content-desc`'te).
- Compose birleştirmesi (merge) bazı yerlerde etiketi **ataya taşır** (feed kartı:
  `"This AI Company Has No Shame, Kurzgesagt, kalan 5:15"` tek düğümde), bazı yerlerde
  **çocukta bırakır** (profil satırı). Yani "merge var, o yüzden etiket atada" **genel bir
  kural değil**; seçici ikisini de denemek zorunda.
- `resource-id` 63 düğümde boş. `testTag` bugün **hiç yok** (`app/src/main` içinde 0 kullanım);
  `testTagsAsResourceId = true` eklenmeden `testTag` uiautomator'da `resource-id` olarak
  **görünmez** (Compose `semantics` başlığı). Ayrıntı ve bedeli §6.3'te.

## 3. Araç karşılaştırması (bu cihazda çalışır mı + lisans)

Termux'ta bugün kurulu olanlar: `openjdk-21`, `nodejs 24`, `python3`, `libxml2`.
`maestro` ve `appium` **kurulu değil** (aşağıdaki "cihazda denenmedi" satırları bu yüzdendir).

| Araç | Lisans | Cihazda gereken | Termux'ta durum | Bu proje için |
|---|---|---|---|---|
| `uiautomator dump` + python/XML | AOSP (`adb` ile gelir) | yok | **Çalışıyor** (ölçüldü, 2 050 ms/dump) | Seçici katmanı için taban; **ağır** ve durum bilmez |
| **Uygulama köprüsü** (`am broadcast`, `DebugBridge`) | bizim (GPL-3.0) | yok | **Çalışıyor** (ölçüldü, 86 ms, 45 op) | **Birincil kanal** |
| `dumpsys activity/window` | AOSP | yok | Çalışıyor | Odak/`mCurrentFocus`, ANR, görev yığını — "hangi ekran" için |
| Maestro | **Apache-2.0** (GitHub API: `Apache-2.0`) | Java 17+ (README: "Maestro requires Java 17 or higher"); kendi aktarım katmanı; YAML akışları | **Denenmedi.** CLI JVM aracı, Java 21 var → *makul*; ancak **Maestro Studio** masaüstü kurulumudur (README: Windows `.exe`, macOS `.dmg`, Linux `.AppImage`) → Termux'ta Studio **pratik değil**. "Tek binary, sürücü yok" iddiası CLI içindir | Akışlar YAML olarak saklanınca CI'ya taşınabilir; ama bizim akışlarımız **CI'da değil**, tur başına çalışıyor → JVM + YAML bakımı kazancı geçer |
| Appium (+ UiAutomator2 driver) | **Apache-2.0** | node + `appium` sunucusu + sürücü + cihazda test APK'sı | Denenmedi. Node 24 var; sunucu süreci + driver kurulumu Termux'ta *mümkün görünüyor* ama **3 katman** | Ağır; yerel istemci için RPC katmanı gereksiz |
| `uiautomator2` (python) | **MIT** (GitHub API) | Python 3.8+; cihaza `atx-agent` + server APK'sı | Denenmedi; arm64 binary'leri var, Termux'ta *muhtemelen* çalışır | Selector API'si güzel (`text`, `textContains`, `description` — README); ama kurulum bir tur, kazanç `ui.sh`'ın 200 satırı |

**Karar (gerekçe):** birincil kanal **uygulama köprüsü**, çünkü (1) 24× hızlı, (2) 28× küçük
çıktı, (3) *alan bilgisi* var — "bütçe 60, kalan 56, kanal tavanı yok" gibi cümleleri
piksellerden çıkarmak zorunda kalmıyoruz, (4) yeni bağımlılık/araç zinciri yok, (5) çevrimdışı
bayrakla (`op offline`) ağ senaryolarını da kapsıyor. Seçiciler **son santim** için: yalnız
"düğme 48 dp mi", "klavye açıkken alan görünüyor mu", "geri uygulamayı kapatıyor mu" gibi
*köprünün göremediği* iddialarda. Maestro/Appium bugün **gerekli değil**: biz onların test
koşucusuna değil, tek tek eylemlere ihtiyaç duyuyoruz.

## 4. Köprüde ne var, ne eksik — ilk 10 doğrulama akışı

Bugün var (45 op, `app/src/debug/kotlin/dev/eytb/debug/DebugBridge.kt`): `dump` · `budget` ·
`cap` · `lock` · `allow` · `unallow` · `pin` · `pin-change` · `reset` · `window` · `appearance` ·
`flush` · `offline` · `subtitles` · `visit` · `visit-keys` · `setup-flag` · `feed` ·
`playlist-{create,rename,delete,move,add,remove,queue}` · `index` · `index-reset` · `playlists` ·
`search` · `history-clear` · `history-delete` · `profile` · `profile-delete` · `denial-probe` ·
`denial-clear` · `tracks` · `live` · `download` · `download-options` · `download-cancel` ·
`download-delete` · `download-delete-all` · `channel-playlists` · `saved-playlists` ·
`saved-playlist-remove`.

| Akış | Bugün (tıklama) | Köprüyle | Eksik |
|---|---|---|---|
| "İndirilenler boş durumu görünüyor" | 1 dokunuş + doğrulama | `op ui` + etiket assert | **`op ui`** |
| "Arama sonucu yerel indeksten mi" | Arama alanı + yazma (klavye riski) | `search` ✓ | — |
| "Bütçe düştü mü" | ekran görüntüsü + göz | `dump.usage.total` ✓ | — |
| "Pencere dışında oynatma reddediliyor" | saat ayarı + ekran | `window` + `play` ✓ | — |
| "Altyazı izi listelendi" | oynatıcı menüsü | `tracks` ✓ | — |
| "Allowlist dışı kanal açılamıyor" | kanal sayfası | `play` + `denial-probe` ✓ | — |
| "Oynatıcı düğmeleri 48 dp" | — | **tıklama gerekmiyor, ölçüm** | `op ui` (bounds) |
| "Geri tuşu uygulamayı kapatmıyor" | BACK + uygulama hayatta mı | `op ui` + süreç kontrolü | **`op ui`** |
| "Klave açıkken arama alanı görünür" | yazma + ekran | `op ui` (+ IME durumu) | `op ui` |
| "Geçmiş silme yalnız veli ekranında" | menü taraması | `history-delete` + `op ui` yokluğu ✓ | `op ui` |

Kalıp şu: **eylem** zaten köprüde (45 op); eksik olan **gözlem** — "şu an hangi düğümler var,
hangi sınırlarda". `op ui` bu boşluğu 987 baytla dolduruyor.

## 5. Ajan protokolü (bağlayıcı kurallar)

1. **Önce köprü, sonra seçici, en son görüntü.** Sıra: `op <alan>` → (`op ui` / `ui.sh`) →
   gerekiyorsa **tek** ekran görüntüsü. Görüntü yalnız "nasıl görünüyor" sorusunun cevabıdır,
   sayı/oran/etiket sorusunun değil.
2. **Etiketle tıkla, hatırlanan koordinatla asla.** `input tap 632 209` yasak: bugün
   "İndirilenler" yerine "Ara"yı açan şey 40 px'lik bu tahmindir. Koordinat yalnız
   `ui.sh tap "<etiket>"` çıktısını teşhis ederken okunur.
3. **Her eylemden sonra durumu doğrula.** Dokunuştan sonra UI özeti değişmediyse eylem
   **başarısız** sayılır (`ui.sh tap` bunu otomatik yapar: 6 kez yeniden dump eder, değişim
   yoksa `FAIL` döner). "Dokundum, olmuştur" diye bir kanıt yok.
4. **`sleep` yerine koşul bekle.** Sabit uyku, yavaş cihazda erken, hızlı cihazda geç biter;
   kural: `ui.sh wait "<etiket>"` (en çok N deneme, aralarda 0.4 s) veya köprüde
   "alan değişti mi" döngüsü. Uyku **yalnız** animasyon süresi sabitken (bottom sheet) kabul.
5. **Klavye durumunu varsayma.** Metin girişi mümkünse köprüden (`search`), UI'dan yazmak
   gerekiyorsa önce `wait "<odak alanı>"` + `dumpsys window | grep mInputMethod` ile klavyenin
   açık olduğunu **doğrula**; `input text` sonrası newline/escape kaybı olur — tek satır yaz,
   yazdıktan sonra alanı dump'la **oku** (bugün bir ajan kaydırma yaparken klavyeye bir karakter
   yazdı).
6. **Tek eylem, tek doğrulama; BACK en çok bir kez.** `input keyevent 4` iki kez art arda
   uygulamayı kapatır (kök ekranda ilk BACK sekmeyi, ikincisi Activity'yi kapatır). Her
   BACK'ten sonra `op ui`/`dumpsys` ile nerede olduğunu doğrula.
7. **`am start` en çok 2.** Uygulama zaten `topResumedActivity` ise başlatma; önce
   `dumpsys activity activities | grep ResumedActivity` oku (bu turda 1 kez kullanıldı).
8. **Cihaz ayarı değiştirme**: dpi, döndürme, uçak modu, pil. Döndürme testi istisna, sonunda
   **eski değere** dönülür.
9. **Bitirişte** `am force-stop dev.eytb` ve allowlist/bütçe/pencere'yi bulunduğun gibi bırak
   (bu turda: Varsayılan 3 kanal/60 dk/07:00–22:00, aktif profil Deniz 4 kanal/60 dk — köprü
   hiçbirini değiştirmedi).

## 6. Araç önerisi — ticket'lar (kod değil)

### 6.1 `op ui` — köprüde kompakt düğüm listesi
**Amaç.** Tek turda okunabilir, eylemli düğüm listesi; ekran görüntüsünün yerini alır.
**Sözleşme.** `am broadcast -n dev.eytb/.debug.DebugBridge -a dev.eytb.DEBUG --es op ui`
→ `state.json` ile **aynı dosyaya değil**, `ui.json` dosyasına (state'i bozmasın) +
`--es match <alt metin>` filtresi (varsayılan: yalnız tıklanabilir + etiketli).

```json
{"screen":"izle","nodes":[{"label":"İndirilenler","role":"button","bounds":[573,131,696,254]}]}
```

**Boyut hedefi (ölçüldü, prototipi bu turda python ile üretildi).** Feed, eylemli-only:
**987 bayt** (~281 token), 16 düğüm. Profil seçici: **611 bayt**. Bugünkü XML 28 118 bayt.
**Kabul ölçütü.** `op ui` çıktısı 1 200 baytı geçmiyor (gerekirse `--es match`); üretim
**20 ms**'nin altında (ağaç zaten bellekte: `ComposeView` → semantics; ilk sürümde
`dumpsys`/uiautomator *kullanılmaz*); `label` alanı `text` **veya** `content-desc`'ten gelir;
etiket çocukta, tıklanabilir ata boşsa `bounds` **atanın** sınırları olur (§2 kuralı);
`role` ∈ `button|tab|field|card|text`.
**Neden köprüde ve neden uiautomator değil.** 86 ms / 3.7 KB köprü çıktısı vs 2 050 ms /
28 KB dump — ve dump bir *başka sürecin* ağacıdır, Compose merge davranışına bağlıdır.
Köprüde semantics'i biz okuyabilirsek `testTag` eklemeden de kararlı etiket üretiriz.

### 6.2 `tools/ui.sh` — seçici yardımcısı (repoda, `tools/` altında)
Bugün `$TMPDIR/ui.sh` olarak **çalıştı**; repoya bu hâliyle girer:

```
tools/ui.sh dump                 # uiautomator → kompakt JSON (stdout)
tools/ui.sh text                 # yalnız etiketler
tools/ui.sh find "<etiket>"      # eşleşen düğümler (JSON)
tools/ui.sh wait "<etiket>" [N]  # koşul bekle: en çok N dump, 0.4 s arayla
tools/ui.sh tap  "<etiket>"      # dump → en küçük kapsayan clickable → merkez → tap → DEĞİŞİM DOĞRULA
```
**Kabul ölçütü.** `tap`, durum değişmezse çıkış kodu ≠ 0 ve `FAIL: ... state unchanged`;
`wait`, etiket görünmezse ≠ 0; hiçbir komut sabit koordinat içermez; her komut kaç adb
çağrısı yaptığını yazar (`steps=N`). Ölçüldü: `wait` **2**, `tap` **5** adb çağrısı
(dump+pull, tap, doğrulama için dump+pull).

### 6.3 `testTagsAsResourceId = true` — **şimdilik hayır** (bedeli var)
Tek satır: kök `ComposeView`'a `Modifier.semantics { testTagsAsResourceId = true }`.
Bedeli/kazancı:

| | |
|---|---|
| Kazanç | `testTag("x")` → uiautomator'da `resource-id="dev.eytb:id/x"`; Maestro/Appium/uiautomator2 seçicileri **kararlı** olur |
| Bedel 1 | Bugün `app/src/main` içinde **0** `testTag` var → bayrağı açmak tek başına **hiçbir şey** kazandırmaz; 10 hedefe `testTag` eklemek gerekir |
| Bedel 2 | Hedeflerin çoğu **Flow'dan kopya** (`tools/copyflow.sh` ile yenilenen ağaç) → eklenen tag'ler yenilemede **kaybolur** |
| Bedel 3 | Ağaçta `resource-id` alanı dolmaya başlar → dump **büyür** (bugün 28 KB; tag'lerle daha da büyür) |
| Alternatif | §6.1 `op ui` etiketi zaten metinden üretiyor; 45 op'luk köprü de zaten var → tag'lerin çözdüğü sorun (kararlı seçici) bizde **çözülmüş durumda** |

**Karar:** bayrak **yalnız** `op ui`'nin doğru etiket üretemediği bir ekran çıkarsa açılır ve o
zaman **ekran başına** `testTag` eklenir, "uygulama geneli" değil. (UI testi altyapısı
`androidTest` ile büyürse karar yeniden açılır.)

### 6.4 Protokolün yeri
§5 kuralları `AGENTS.md`'ye **taşınacak** (bugünkü "cihazda kanıt: tap değil, debug köprüsü"
maddesinin devamı olarak) — bu turda AGENTS.md değiştirilmedi (görev: yalnız doküman).

## 7. Kanıt: scratch yardımcı uçtan uca çalıştı

`$TMPDIR/ui.sh` ile, mevcut build üzerinde, hiçbir koordinat elle yazılmadan:

| Komut | Sonuç | Adb adımı |
|---|---|---|
| `ui.sh wait "Deniz"` | `ok: 'Deniz' visible (try 0)` | 2 |
| `ui.sh tap "Deniz"` | `tap 'Deniz' at (540 547) -> state changed` | 5 |
| `ui.sh tap "Geçmiş"` | `tap 'Geçmiş' at (540 2273) -> state changed` (ekran: Geçmiş, "Daha önce izlenenler") | 5 |
| `ui.sh tap "İzle"` | geri dönüş | 5 |
| **`ui.sh tap "İndirilenler"`** | **`tap 'İndirilenler' at (634 192) -> state changed`** → iniş ekranı: `Geri, İndirilenler, Henüz indirme yok` | 5 |

Beşinci satır bugünün hatasının **tam tersi**: aynı etiket, koordinat tahmini olmadan, doğru
hedefe. Koordinat yaklaşımıyla aynı akış: `screencap` (1 komut, 408 ms) → görseli **oku**
(1 tur) → `input tap <tahmin>` → doğrulamak için **tekrar** `screencap` + oku (1 tur). Yani
en az **2 görsel tur** ve ~154 KB bağlam; hata olursa (bugün oldu) **+1 tur**. Yardımcıyla:
**1 bash turu**, 5 adb adımı, ~1 KB metin.

## 8. Doğrulanmamış / sınırlar

- **Maestro Termux'ta denenmedi** (kurulu değil). README yalnız "Java 17+" diyor; Studio'nun
  masaüstü kurulumu olduğu README'den okundu — Termux'ta çalışacağı **iddia edilmiyor**.
  CLI'ın cihazda ek bir APK/aktarım katmanı kurup kurmadığı bu turda **doğrulanmadı**.
- Appium ve `uiautomator2` de kurulmadı; "Termux'ta çalışır" cümlesi **çıkarım**, ölçüm değil.
- Görsel token aralığı (1 000–3 400) sağlayıcıya bağlıdır; bu notta **bayt** ölçüldü, token
  çevrimi tahmindir. Metin için karakter/3.5 kullanıldı (Türkçe'de UTF-8 baytı karakterden
  büyük: 28 118 bayt = 28 106 karakter).
- `uiautomator dump` süresi ekran karmaşıklığına göre değişir; ölçüm bu cihazda, bu build'de.
- `op ui`'nin 20 ms hedefi **tasarlanmış** hedeftir; bugün böyle bir op yok, ölçülmedi.

## 9. Kaynaklar

- Semantics | Jetpack Compose (developer.android.com/develop/ui/compose/testing/semantics) — semantik ağacı, `contentDescription`, merge
- Maestro deposu (github.com/mobile-dev-inc/maestro) — "Maestro requires Java 17 or higher",
  "single binary with no drivers or SDK", YAML akışları; lisans **Apache-2.0** (GitHub API)
- Maestro QuickStart (docs.maestro.dev/getting-started/installing-maestro) — Studio masaüstü
  kurulumları (`.exe`, `.dmg`, `.AppImage`)
- Appium deposu (github.com/appium/appium) — npm ile kurulum; lisans **Apache-2.0** (GitHub API)
- uiautomator2 (github.com/openatx/uiautomator2) — Python 3.8+, `text/textContains/description`
  seçicileri; lisans **MIT** (GitHub API)
- UIAutomator (developer.android.com/training/testing/other-components/ui-automator) — `UiSelector` temeli
