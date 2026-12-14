# Mimari seçenekler: önce ölç, sonra yargıla

**Soru:** eytb gerçekte nerede zaman harcıyor ve şu teknolojiler gerçekten yardım eder mi:
WASM (Chicory / wasm3), native `.so` (NDK, `media3-decoder-ffmpeg`, ffmpeg), SQLite
eklentileri (ICU tokenizer, FTS5, bundled build) veya başka bir depolama motoru?

**Kısa cevap:** Hayır. Ölçülen en pahalı yol ağdır (sayfa başına 290 ms); en çok tartışılan
yol ise zaten bedava (arama 6 ms, 500 satır ekleme 2 ms). Aşağıdaki her sayı cihazda
ölçüldü; ölçülmeyenler açıkça **ölçülmedi** yazıyor.

---

## 1. Yöntem

| Alan | Değer |
|---|---|
| Cihaz | `localhost:5555` (fiziksel), Android 16, API 36 |
| Uygulama | `dev.eytb` 0.1.0 (versionCode 1), debug köprüsü açık |
| Ölçüm aracı | `am broadcast -n dev.eytb/.debug.DebugBridge` + `logcat -s EytbApp,EytbIndex` + `state.json` |
| Süre ölçümü | cihaz tarafı `date +%s%N`, `state.json` yazımını yoklayarak |
| Profilleyici | **kullanılmadı** — `simpleperf` denemedi; CPU profili **ölçülmedi** |

Aramanın *kendi* işi, `am broadcast` çağrısı döndükten sonra dosyanın yazılmasına kadar
geçen süre olarak ölçüldü; böylece `am` süreç başlatma + Binder teslimi (~28 ms, `dump`
taban çizgisi) ayıklandı. Kalan FTS4 + katlama + JSON yazımıdır.

---

## 2. Taban çizgisi (ölçüldü)

| # | Ölçüm | Değer | Kaynak |
|---|---|---|---|
| 1 | Arama, uçtan uca (`op search`, IPC dahil) | **23–42 ms** | `op search` yoklaması |
| 2 | Arama, *kendi işi* (IPC hariç) | **5–16 ms**, medyan **6 ms** | aynı, `tb→tf` farkı |
| 3 | İndeks sayfası (HTTP + parse + upsert) | **medyan 290 ms**, ortalama 310 ms, n=22 | `EytbIndex` sayfa damgaları |
| 4 | İlk sayfa (soğuk: Room açılışı + ilk InnerTube isteği) | **≈4 600 ms** | yayın 12:30:43.805 → ilk satır 12:30:48.423 |
| 5 | Açılış `Restore` (disk işi) | **107 / 108 / 116 ms** | `açılış geri yüklemesi bitti` |
| 6 | `am start -W` TotalTime (3 soğuk açılış) | **360 / 368 / 365 ms** | aynı üç açılış |
| 7 | Release APK (imzasız) | **13 554 488 B ≈ 12,9 MiB** | `app-release-unsigned.apk` |
| 8 | Debug APK | **23 293 773 B ≈ 22,2 MiB** | `app-debug.apk` |
| 9 | APK'daki native kütüphane | **2 dosya, 17 KB toplam** (`libandroidx.graphics.path.so`) | `unzip -l` |
| 10 | İndeks boyutu | **714 video**, 4 kanal, `bound=500`/kanal | `state.json` |
| 11 | Platform SQLite FTS desteği | `libsqlite.so`: **4×"fts4", 0×"fts5"** | `strings /system/lib64/libsqlite.so` |
| 12 | CLI SQLite | 3.50.6 (yalnız CLI; framework sürümü ayrı) | `sqlite3 --version` |
| 13 | `op tracks` (çıkarım + manifest), IPC sonrası | **5–9 ms** | 3 video, gerçek yük (4× vp9, 3 altyazı) |

**Yorum.** 2 ile 3 arasındaki uçurum bu belgenin tamamını belirliyor: yerel iş
mikrosaniye ölçeğinde, ağ ise yüz milisaniye ölçeğinde.

---

## 3. Zaman nereye gidiyor: 290 ms'lik sayfanın bütçesi

| Bileşen | Süre | Nasıl ölçüldü |
|---|---|---|
| HTTP + InnerTube/HTML parse | **≈288 ms** | 290 ms sayfa − 2 ms SQLite |
| SQLite FTS4 upsert (500 satır) | **2 ms** | sentetik, cihazda `sqlite3 .timer` |
| Arama sorgusu (714 satır) | **<1 ms** | sentetik, `MATCH 'kurz* space*'` |
| Arama sorgusu (50 000 satır) | **3 ms** | sentetik, aynı sorgu |

Bu tablo bir *çıkarma* işlemidir: SQLite payı ölçüldü (2 ms), kalanı ağ kabul edildi.
Ağ ve parse'ın **kendi aralarındaki** bölünmesi **ölçülmedi** (profiler yok).

> **Sayfa başına video/dk ölçülmedi.** Tarama penceresi 714 videonun tamamını yeniden
> çekmedi (0 yeni satır buldu), bu yüzden "dakikada kaç video" gerçek bir sayı olarak
> çıkmıyor. Elimizde olan **sayfa maliyeti**: 290 ms. NewPipe kanal sayfası varsayımıyla
> (≈30 video/sayfa, *doğrulanmadı*) üst sınır ≈6 200 video/dk olurdu; bu bir türetme,
> ölçüm değil.

---

## 4. Aday teknolojiler

### 4.1 WASM (Chicory saf-JVM, veya wasm3/Wasmtime + NDK)

| | |
|---|---|
| Neyin yerine geçer | Hiçbir şey. Değiştirecek bir hedef yok: uygulamada yorumlayıcı işi yapan tek şey Rhino (JS, `org.mozilla:rhino:1.8.1`) ve o da `:data-extractor` içinde NewPipeExtractor'ın player-JS çözümlemesi için |
| Ölçülen/ beklenen kazanç | **Yok.** Yerine geçeceği en pahalı yerel iş 6 ms (arama) veya 2 ms (insert). WASM yorumlayıcısı bunun üstüne kendi dispatch maliyetini ekler |
| Maliyet | Chicory ≈1–2 MB dex + motor başlatma; NDK yolu `libwasmtime.so`/`libwasm3.so` iki ABI'de (arm64+armv7) |
| Lisans | Chicory Apache-2.0 · wasm3 MIT · Wasmtime Apache-2.0+LLVM istisnası |
| **Karar** | **Reddet** |

Gerekçe: JVM üstünde WASM üstünde Kotlin'in yaptığı işi yapmak, yerine geçtiği Kotlin'den
her zaman yavaştır ve burada değiştirilecek Kotlin zaten 2–6 ms. Sandbox argümanı da
geçersiz: `:policy`/`:gate` zaten saf Kotlin ve tek içerik yolu (ADR-0001) yeniden
yazılarak değil, *korunarak* güvenli. Chicory'nin olgunluğu **doğrulanmadı**.

### 4.2 Native `.so`

Üç ayrı iddia var; ayrı ayrı yargılanır.

| Alt-aday | Neyin yerine | Ölçüm / beklenti | Maliyet | Lisans | Karar |
|---|---|---|---|---|---|
| Türkçe katlama / indeksleyici NDK | `TurkishFold` (83 satır Kotlin) | Katlama, 6 ms'lik aramanın **içinde**; sıfıra indirse kazanç ≤6 ms | NDK toolchain + 2 ABI + JNI sınırı | — | **Reddet** |
| `media3-decoder-ffmpeg` | cihazın eksik kodekleri | Cihazda `vp9`, `avc1`, `opus` çözücüleri var (`op tracks`: itag 244 vp9 seçildi, oynatılabilir). Eksik kodek **ölçülmedi** (hiçbir videoda çözülemeyen kodek görülmedi) | `libffmpegJNI.so` iki ABI'de ≈10–20 MB APK (boyut *doğrulanmadı*) | LGPL/GPL — GPL-3 ile uyumlu | **Ertele** (kanıt yok) |
| ffmpeg ile mux | ADR-0010'un kaldırdığı mux adımı | **Yeniden getirilmemeli.** ADR-0010: DVR içeriği `vp9`/`webm`, mux hattı MP4 istiyordu → 5 bitmiş yayında 5 vp9, 0 avc1; mux o içeriği hiç indiremiyordu. ExoPlayer `MergingMediaSource` zaten birleştiriyor | — | — | **Reddet** |

Bugün APK'da **17 KB** native kütüphane var (bkz. tablo #9). Yani `.so` eklemek, bugün
sıfır olan bir maliyet kalemini büyütmek demek — karşılığında ölçülmüş hiçbir kazanç yok.

### 4.3 SQLite

| Seçenek | Durum | Karar |
|---|---|---|
| Mevcut FTS4 + ön-katlanmış sütun | Zaten yapılmış (`video_fts`, `title_folded`, `channel_name_folded`, `@Fts4` in `VideoEntity.kt`) | **Koru** |
| ICU tokenizer (özel tokenizer) | Ön-katlama aynı işi yapıyor; aramada tokenizer payı ölçülemedi çünkü **tüm arama 6 ms** | **Gerek yok** |
| FTS5 (bundled `sqlite-android` / requery) | Cihazda doğrulandı: framework `libsqlite.so` FTS5 içermiyor (0 eşleşme), FTS4 içeriyor (4). FTS5'in vereceği şey `bm25` ve daha iyi tokenizer; 714 satırda `MATCH` **<1 ms** | **Gerek yok** |
| Room'u bırakıp ham SQLite | Room bir *kod üreteci*; çalışma zamanı maliyeti sorgu başına mikrosaniye. Ölçülen 6 ms'nin ne kadarının Room olduğu **ölçülmedi**, ama üst sınırı 6 ms | **Reddet** |

FTS5'in gerçek faydası sıralama (relevance) olurdu; o bir *özellik* kararı, *performans*
kararı değil. Performans argümanıyla FTS5'e geçmek ölçümle desteklenmiyor.

### 4.4 Depolama: FTS4 doğru indeks mi, bellek içi trie mi?

**Kesişim noktası ölçüldü.** Aynı `MATCH` sorgusu:

| Satır | Süre (cihaz, sentetik) |
|---|---|
| 700 | **<1 ms** |
| 50 000 | **3 ms** |

Bellek içi sıralı dizi/trie'nin kazanacağı bant, FTS4'ün 10 ms'yi aştığı yer, yani
kabaca **≥500 000 satır** (≈70× bugünkü 714; ≈1 000 kanal × 500 sınırı). Ürün sınırı
kanal başına 500 (`BackfillRules.DEFAULT_DEPTH`), pratik üst sınır birkaç bin satır.
**Bellek içi indeks ve başka depolama motoru: gerek yok.** Ayrıca bellek içi indeks
soğuk açılışta yeniden kurulum ister — 108 ms'lik açılış bütçesine *ek* maliyet.

### 4.5 HTTP katmanı

| | |
|---|---|
| Bugün | `:net` `cronet-embedded` (143.7445.0) + `media3-datasource-cronet` ilan ediyor; `:data-extractor` ise `HttpURLConnection` kullanıyor (`HttpFetcher.kt`) |
| **Ölçülen sürpriz** | Ne release ne debug APK'da **`libcronet.so` yok** (0 eşleşme) ve hiçbir dex'te `CronetEngine` referansı yok. Yani Cronet bugün APK'ya **0 bayt** maliyetle giriyor — çünkü hiç girmiyor |
| Yorum | İki olasılık: (a) derlenmiş APK'lar `:net` bağlanmadan önce üretildi, (b) bağımlılık gerçekten kullanılmıyor. Hangisi olduğu **ölçülmedi**. Eğer (a) ise, Cronet gerçekten paketlendiğinde iki ABI'de ≈10+ MB ekler (boyut **doğrulanmadı**) — APK'nın 13,5 MB'tan ~24 MB'a çıkması demek |
| Brotli / HTTP/3 | Kazanç yalnız indirme/akış bant genişliğinde; 290 ms'lik sayfa süresinin ne kadarının transfer, ne kadarının parse olduğu **ölçülmedi** | 
| **Karar** | **Ertele** — önce (a)/(b) sorusu çözülmeli. Bu bir performans değil, *doğruluk* sorunu |

---

## 5. Sıralı karar

### Yapılacaklar (sayıların haklı çıkardığı)

| # | İş | Beklenen kazanç | Maliyet |
|---|---|---|---|
| 1 | Cronet'in APK'da olup olmadığını saptamak (a/b sorusu) | Belirsizlik kaldırma; ya ~10 MB APK ya da ölü bağımlılık temizliği | 0 — `assembleRelease` + `unzip -l \| grep libcronet` |
| 2 | İlk sayfa maliyetini (≈4,6 s) parçalara ayırmak: Room açılışı mı, ilk InnerTube isteği mi | Soğuk tarama gecikmesi; kullanıcı bunu "uygulama yavaş" olarak görüyor | küçük: `SystemClock` sayaçları, profiler yok |

### Gerek yok (ölçüm çürüttü)

| # | İş | Neden |
|---|---|---|
| 3 | ICU tokenizer / FTS5 / bundled SQLite | Tam arama 6 ms; `MATCH` 50 000 satırda 3 ms |
| 4 | Bellek içi indeks / başka depolama motoru | Kesişim ≈500 000 satır; ürün sınırı birkaç bin |
| 5 | Türkçe katlama için NDK `.so` | Katlama 6 ms'nin altında bir bileşen |
| 6 | Room'u bırakmak | Kazanç üst sınırı 6 ms |
| 7 | WASM (Chicory veya NDK) | Yerine geçecek yorumlanacak iş yok |

### Reddet (gerekçeli)

| # | İş | Neden |
|---|---|---|
| 8 | ffmpeg ile mux | **ADR-0010** bunu bilerek kaldırdı: DVR içeriği vp9/webm, mux hattı MP4 istiyordu, 5/5 yayında avc1 yoktu. Geri getirmek aynı hatayı geri getirir; `MergingMediaSource` zaten birleştiriyor |
| 9 | `.so` ekleyerek "hızlandırma" | Bugün APK'da 17 KB native var; eklenecek her `.so` iki ABI'de ölçülmemiş bir kazanç için ölçülen bir maliyet ekler |

### Ertele (ölçüm eksik)

| # | İş | Hangi ölçüm eksik |
|---|---|---|
| 10 | `media3-decoder-ffmpeg` | Cihazda çözülemeyen bir kodek hiç görülmedi; önce "hangi videoyu oynatamadık" kaydı gerekli |
| 11 | Brotli / HTTP/3 | Sayfa süresinin transfer/parse bölünmesi ölçülmedi |
| 12 | Sayfa başına video/dk | Tam tarama (0→500) yapılmadı; indeks silmeden ölçülemez |

---

## 6. Açık sorular (dürüstçe ölçülmedi)

1. 290 ms'lik sayfa süresinin ağ / parse bölünmesi — profiler kullanılmadı.
2. CPU profili (en kötü yol) — `simpleperf` denenmedi.
3. Tam taramanın video/dk cinsinden hızı — tarama yalnız pencereyi yeniledi (0 yeni satır).
4. Cronet'in neden APK'da olmadığı — bulgu ölçüldü, nedeni değil.
5. Bu belgedeki tüm üçüncü taraf sürüm/olgunluk/mB iddiaları **doğrulanmadı** (web araması yapılmadı).

---

## 7. Ticket önerileri

Yalnızca yukarıdaki sayıların haklı çıkardığı iki iş:

| Ticket | Başlık | Kabul ölçütü |
|---|---|---|
| **T-1** | `:net` ve Cronet'in gerçekten APK'da olup olmadığını saptamak | `assembleRelease` sonrası `unzip -l app-release-unsigned.apk \| grep libcronet` **ya** bir satır döner **ya da** `:net` bağımlılığı kaldırılır. İkisi değilse ticket kapanmaz. Ölçüm: APK boyutu önce/sonra |
| **T-2** | İlk indeks sayfasının ≈4,6 s'sini bileşenlerine ayırmak | `IndexSweeper` ilk sayfa için `db open` / `fetch` / `parse` sayaçlarını `Log.i` ile yazar; cihazda üç soğuk taramada toplamı ≈4,6 s'ye eşitlenir (±%10) |

**Önerilmeyen ticket'lar:** WASM, NDK katlama, FTS5, bellek içi indeks, ffmpeg-mux.
Bunlar için ölçüm yok — ve var olan ölçümler aleyhlerine.

---

## 8. Tek cümlelik cevaplar

- **WASM yardım eder mi?** Hayır. Yerine geçeceği yerel iş 2–6 ms; yorumlayıcı katmanı yalnız ekler.
- **`.so` yardım eder mi?** Hayır. APK'da bugün 17 KB native var; eklenecek her kütüphane ölçülmüş bir maliyet, ölçülmemiş bir kazanç.
- **SQLite değişikliği yardım eder mi?** Hayır. FTS4 50 000 satırda 3 ms; 714 satırda <1 ms.
- **Gerçek darboğaz?** Ağ. Sayfa başına 290 ms'nin ≈%99'u, artı açılışta bir kez ≈4,6 s.
