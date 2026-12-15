# Ticket 06 — Yerel arama indeksi: depolama, Türkçe, backfill

> **Sonradan karar (2026-12-14):** derinlik varsayılanı **500 → 2000** (sert tavan). Ürün sahibi
> cihazda 500'den fazla videolu iki kanalın tam 500'de durduğunu, eski videoların aranamadığını
> gördü; değiştirecek bir ebeveyn ayarı yoktu. Dolum ilerleyici olduğu için ilk kullanılabilirlik
> değişmez, yalnız "hazır" durumu gecikir (büyük kanalda ≈67 istek). Mevcut kanallar `track()`'teki
> "derinlik artırıldıysa hazır kanal yeniden doldurulur" yoluyla yeni hedefe yürür. Bu belirtideki
> 500 önerisi ve "300 istek/gün" bütçesi (kodda hiç uygulanmadı) tarihseldir.


**Tarih:** 2026-12-12
**Kapsam:** `.scratch/eytb-v1/issues/06-yerel-arama-indeksi.md`, ADR-0003 (arama yerel indekste), ADR-0001 (fail-closed kapı)
**Yöntem:** iddia edilen her sayı bu oturumda çalıştırılarak üretildi; çalıştırılamayan şeyler `(unverified)` ile işaretlendi. Ölçüm cihazı: OnePlus PJZ110, Android 16 (API 36), `/system/lib64/libsqlite.so` = SQLite **3.50.6**, veritabanı `:memory:`. AOSP kaynak iddiaları ilgili tag'in build dosyasından okundu.
**Not:** `docs/research/ticket-05-channels.md` başladığımda **yoktu**; yazarken çıktı ve sonunda **uzlaştırıldı** — çakışan tek nokta §7.6'da açıkça ele alındı, §4.2'de onun backfill maliyet bulguları kullanıldı. Bu arada `ContentSource` arayüzü de değişti (sayfalama cursor'a döndü, `isShort` üç değerli oldu); buradaki alıntılar **son hâle** göre güncellendi.

---

## TL;DR

1. **Depolama: Room 2.8.5 + `@Fts4` (`unicode61`) üzerine kurulu, türetilebilir (rebuild edilebilir) bir indeks.** FTS5 **minSdk 26'da ulaşılamaz**: AOSP'nin SQLite build'i `SQLITE_ENABLE_FTS3/FTS4` ile derleniyor, `FTS5` yok — API 36'da bile (`no such module: fts5`), ve Room'da **hiçbir yayınlanmış sürümde `@Fts5` yok**. FTS5'in tek yolu `BundledSQLiteDriver` ve bu, bu projenin iki ABI'si için **+2,4 MiB APK** demek. Buna değmez.
2. **Türkçe: `unicode61` tek başına yetmez, ama neredeyse yeter.** Ölçtüm: `unicode61` `İ→i`, `I→i`, `ş→s`, `ğ→g`, `ü→u`, `ö→o`, `ç→c` yapıyor — **yalnızca `ı ↔ i` ayrımını koruyor**. Yani `kılıç` indekste `kılıc` oluyor ve çocuk `kilic` yazınca **hiçbir şey bulamıyor**. Çözüm: indekslenen sütun **katlanmış (folded) bir gölge sütun**; arama sorgusu da aynı fonksiyondan geçer. Katlama fonksiyonu NFD → `\p{Mn}` sil → `lowercase(Locale.ROOT)` → `ı→i`. Bu, `I/İ/ı/i` dördünü de tek harfe indirir, dolayısıyla çocuğun klavyesi ne üretirse üretsin sonuç aynı olur.
3. **`videoId → channelId` haritası içerik kapısının yetkili haritası olmalı** (izin kaynağı değil): teyitli (`verified`) bir satırda kanal allowlist dışıysa kapı **hiç istek atmadan** reddeder ve çevrimdışıyken de karar verir. İndekste yoksa/teyitli değilse: çevrimdışıysa **reddet**, çevrimiçiyse ağdan öğren (tek yetkili kaynak), cevabı teyitli olarak yaz. `videoId→channelId` YouTube'da değişmez, dolayısıyla bayat harita *yanlış izin* üretmez; hatalı *atıf* riski `verified` bayrağı + oynatma anındaki çapraz kontrole kapatılır (§7.6).

---

## 0. Bugün repoda ne var (kararı bağlayan noktalar)

| Gerçek | Kanıt |
|---|---|
| `minSdk = 26`, `compileSdk/targetSdk = 36` | `app/build.gradle.kts:16` |
| Yalnızca `arm64-v8a` + `armeabi-v7a` paketleniyor | `app/build.gradle.kts:25` |
| Room **yok**, KSP **yok** (build'de hiç yok) | `gradle/libs.versions.toml` (tam dosya), `build.gradle.kts:1-6` |
| Kotlin 2.2.20, AGP 8.13.2 | `gradle/libs.versions.toml:8-9` |
| `:data-extractor` modülü var (`HttpFetcher`, `ExtractorDownloader`) | `settings.gradle.kts:29`, `data-extractor/src/main/kotlin/dev/eytb/data/` |
| Kapı, `videoId`'den kanalı **ağdan** öğrenmek zorunda | `gate/src/main/kotlin/dev/eytb/gate/GatedContentSource.kt:39-49`, yorumu `:40-41` |
| `VideoStreams` `channelId` taşıyor; `VideoSummary` `channelId`+üç değerli `isShort` taşıyor | `gate/.../ContentSource.kt:11-19`, `:21-35` |
| `PolicyEngine.decide(videoId, channelId)` sadece kanala bakıyor | `policy/src/main/kotlin/dev/eytb/policy/PolicyEngine.kt:51`, `:57` |
| Sayfalama **cursor'a** döndü (ticket 05'in etkisi): `UploadsPage` + `channelUploads(channel, cursor)` | `gate/.../ContentSource.kt:58-62`, `:81` |

`:data-extractor` bugün yalnızca indirme katmanı; indeks **ayrı bir modül** olmalı (öneri: `:data-index`), çünkü `data-extractor` extractor'a bağımlı ve indeksin saf kısmı (katlama, sorgu kurma) Android'siz test edilebilmeli.

---

## 1. Depolama motoru

### 1.1 Asıl mesele: FTS5 minSdk 26'da var mı?

**Hayır. Dört bağımsız kanıt:**

**(a) AOSP'nin SQLite build bayrakları — FTS5 hiç yok.**

`platform_external_sqlite`, `dist/Android.mk` @ `android-8.0.0_r1` (API 26'nın kendisi):

```
-DSQLITE_ENABLE_FTS3
-DSQLITE_ENABLE_FTS3_BACKWARDS
-DSQLITE_ENABLE_FTS4
-DSQLITE_ENABLE_ICU
```

Aynı dosya `dist/Android.bp` olarak `android-9.0.0_r1` … `android-15.0.0_r1` arasında **birebir aynı FTS satırlarını** taşıyor. `SQLITE_ENABLE_FTS5` **hiçbirinde yok** — 2025 AOSP'sinde bile.

**(b) API seviyesine göre platform SQLite sürümü** (`dist/sqlite3.h` `SQLITE_VERSION`, aynı tag'lerden):

| API | Android | SQLite | FTS3/FTS4 | FTS5 |
|---|---|---|---|---|
| 26 | 8.0 | **3.18.2** | var | **yok** |
| 28 | 9.0 | 3.22.0 | var | **yok** |
| 29 | 10.0 | 3.22.0 | var | **yok** |
| 30 | 11.0 | 3.28.0 | var | **yok** |
| 31 | 12.0 | 3.32.2 | var | **yok** |
| 33 | 13.0 | 3.32.2 | var | **yok** |
| 34 | 14.0 | 3.39.2 | var | **yok** |
| 36 | 16 | 3.50.6 (ölçüldü) | var | **yok** |

**(c) Cihazda çalıştırıldı** (Android 16, sistem `libsqlite.so`, `ctypes` ile):

```
sqlite3_libversion()                                → 3.50.6
CREATE VIRTUAL TABLE t5 USING fts5(x)               → "no such module: fts5"   ← hata
CREATE VIRTUAL TABLE t4 USING fts4(x, tokenize=unicode61)          → OK
CREATE VIRTUAL TABLE t4i USING fts4(x, tokenize=icu)               → OK
CREATE VIRTUAL TABLE t4d USING fts4(x, tokenize=unicode61 'remove_diacritics=2') → OK
```

Ek olarak `/system/lib64/libsqlite.so` içinde `fts3`, `fts4`, `unicode61`, `porter`, `icu_load_collation`, `libandroidicu.so` string'leri var; **`fts5` string'i bir kez bile geçmiyor** (`strings | grep -ci fts5` → `0`).

**(d) Room tarafı.** `androidx.room:room-fts` diye bir artifact **yok** (Google Maven: `room-fts/2.8.4/…pom` → **404**; `room-common` → 200). Room'un FTS desteği `room-common` içindeki annotation'lardadır ve `room-common:2.8.5-sources.jar` (en son yayınlanan sürüm, `maven-metadata.xml`) şunları içeriyor:

```
commonMain/androidx/room/Fts3.kt
commonMain/androidx/room/Fts4.kt
commonMain/androidx/room/FtsOptions.kt        ← Fts5.kt YOK
```

Google'ın kendi dokümanı `@Fts5`'ten bahsediyor **ve aynı paragrafta şunu söylüyor**: *"If you use BundledSQLiteDriver, Room supports all FTS versions regardless of the Android SDK version"* — yani AndroidSQLiteDriver ile FTS5'in SDK'ya bağlı olduğunu Google da kabul ediyor (`developer.android.com/training/data-storage/room/defining-data`, "Support full-text search", 2026-12-12'de okundu). Bu doküman yayınlanmamış Room sürümünü anlatıyor; **yayınlanmış hiçbir Room'da `@Fts5` yok**.

**Sonuç:** FTS5'i API 26'da elde etmenin tek yolu SQLite'ı APK'ya gömmek (`androidx.sqlite:sqlite-bundled` + `BundledSQLiteDriver`) ve `@Fts5` olmadığı için SQL'i elle yazmak. Maliyeti:

`sqlite-bundled-android:2.6.2` AAR = **2 537 459 B**, içinde `libsqliteJni.so`:
`arm64-v8a` 1 310 776 B, `armeabi-v7a` 1 253 332 B, x86 1 159 896 B, x86_64 1 220 840 B.

Bu proje iki ABI paketlediği için (`app/build.gradle.kts:25`) **≈ +2,4 MiB** (native lib'ler `extractNativeLibs=false` ile sıkıştırmasız durur; bu AGP yapılandırmasında doğrulanmadı). Üstüne: ikinci bir SQLite motoru (sayfa cache'i ayrı), KMP driver katmanı, ve tüm DB'nin o motora taşınması. **Reddedildi.**

### 1.2 Adayların karşılaştırması

| Aday | API 26 | APK maliyeti | 50k'da sorgu | Türkçe | Yükseltme maliyeti |
|---|---|---|---|---|---|
| **Room 2.8.5 + `@Fts4` (unicode61) + katlanmış sütun** | ✅ | ~+0,7 MB dex (`room-runtime-android` AAR 572 156 B, `classes.jar` 610 605 B / 316 sınıf; `isMinifyEnabled=false` olduğu için küçülmez) | **0,01–6 ms** (ölçüldü) | ✅ gölge sütunla | KSP eklentisi + `schemaLocation` |
| Room + FTS5 (`BundledSQLiteDriver`) | ⚠️ sadece gömülü SQLite ile | **+2,4 MiB** .so | ~aynı | aynı | +driver soyutlaması, +elle SQL (`@Fts5` yok) |
| Room tablo + `LIKE '%x%'` | ✅ | aynı | **16 ms** (tam tarama) | katlama yine Kotlin'de | en az |
| Sadece `MATCH` ham SQL (Room'suz) | ✅ | en az | aynı | aynı | migration'ları elle yaz |
| ObjectBox / Realm | — | ek native lib / ABI | — | — | derinlemesine incelenmedi; ObjectBox'un ücretsiz sürümünde FTS yok `(unverified)`, Realm'in bakım durumu `(unverified)` |
| Açılışta bellekte yeniden kur | ✅ | 0 | kurulum **0,55 s** (ölçüldü) | ✅ | kaynak satırlar yine diskte olmalı → iki kat iş |

### 1.3 Ölçümler (50 000 satır, sentetik Türkçe başlık, `:memory:`)

Sorgu gecikmesi (25–30 tekrar, p50/p95):

| Sorgu | p50 | p95 | isabet |
|---|---|---|---|
| `LIKE '%kilic%'` (tam tarama, katlamasız) | **16,03 ms** | 16,16 | 0 |
| `LIKE '%sark%'` (kelime ortası) | 15,51 ms | 15,55 | 0 |
| `LIKE 'cocuk%'` (önek) | 2,47 ms | 2,51 | 0 |
| FTS4 `MATCH 'kilic'` | **0,01 ms** | 0,01 | 0 |
| FTS4 `MATCH 'cocuk'` | 5,94 ms | 6,32 | 3 179 |
| FTS4 `MATCH 'cocuk*'` | 5,92 ms | 5,96 | 3 179 |
| FTS4 `MATCH 'cocuk OR sark*'` | 11,43 ms | 11,56 | 6 051 |
| FTS4(harici içerik) MATCH + JOIN + `ORDER BY uploaded_at DESC` + LIMIT 30 | **0,94 ms** | — | 30 |
| Kanal sayfası (indeksli, keyset) | 0,06 ms | 0,06 | 30 |
| Global feed keyset sayfası | 0,05 ms | — | 30 |

Yazma/kurma: 50k düz INSERT **0,39 s**; FTS4 bağımsız tabloyu `INSERT … SELECT` ile doldurma **0,16 s**; **harici içerik `rebuild` 0,04 s**; `optimize` 0,01 s.

> Tablodaki `isabet=0` satırları ölçüm hatası değil, **ölçümün kendisi**: korpus `kılıç`/`çocuk` gibi gerçek Türkçe harflerle dolu, `LIKE` ASCII karşılığını bulamıyor (`ç`≠`c`) ve `unicode61` `ı`'yı katlamıyor (`kılıc`≠`kilic`). İşte bu yüzden §2.4'teki katlanmış sütun şart.

Disk (KiB, `dbstat`):

| Nesne | KiB |
|---|---|
| `video` (id, video_id, title, title_norm, channel_id, uploaded_at) | 7 172 |
| `video_id` UNIQUE autoindex | 1 092 |
| `idx_feed(uploaded_at DESC)` | 668 |
| **FTS4 harici içerik** (`segments` 588 + `docsize` 480) | **1 068** |
| FTS4 bağımsız tablo (metnin kopyasıyla; `content` 3 412 + `segments` 1 592 + `docsize` 528) | 5 532 |

Yani **50 000 video ≈ 10 MB**, FTS'in payı **~1 MB** (harici içerikle). Bağımsız FTS tablosu seçilirse FTS'in payı 5,4 MB olur — 4 MB'lık fark için Room'un trigger'larını kaybetmeye değmez.

**Ölçüm uyarısı:** bunlar `:memory:` ve Room/JNI katmanı olmadan alındı. Gerçek tablette disk I/O + Room cursor sarmalama ile **2–4× yavaş** beklenmeli `(unverified, tahmin)`. Yani orta seviye bir tablette en kötü durum FTS ~25 ms, `LIKE` ~50 ms. İkisi de debounce'lu bir arama kutusunda kabul edilebilir; fark, `LIKE`'ın ölçeklenmemesi (satır sayısıyla doğrusal) ve **sıralama üretememesi**.

### 1.4 Karar

**Room 2.8.5 + `@Fts4(contentEntity = VideoEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)`**, indekslenen sütun katlanmış `title_folded`.

Neden:

- **minSdk 26'da bugün çalışıyor**, ek native lib yok, ek ABI yok, ek SQLite motoru yok.
- FTS'in tüm maliyeti bir annotation + bir DAO sorgusu; `LIKE`'a göre ek karmaşıklık neredeyse sıfır, kazanç 16 ms → 0,01–6 ms.
- **Harici içerik modu** (Room `contentEntity`) trigger'ları kendisi kurar (Room'un `Fts4.kt:93-116` KDoc'u: *"Room will create the necessary triggers to keep the tables in sync… all write operations should be performed against the content entity table"*), disk maliyeti 1/5'e iner, ve indeks **tamamen türetilebilir** olduğu için **şema migration'ı gerekmez**: indeks şeması değişirse `DROP` + `CREATE` + `rebuild` (50k'da 0,04 s) yeterli. Bu, Room'un `AutoMigration` yükünü indeksten tamamen çıkarır.
- `LIKE` **yedek yol olarak bedava**: katlanmış sütun zaten var. Bir OEM cihazında `CREATE VIRTUAL TABLE` beklenmedik şekilde patlarsa arama `LIKE '%tok%'` ile aynı aday kümesini döndürür (yavaş ama doğru; **fail-open değil**, çünkü kapı kapısında kalıyor). Bu yüzden `CREATE` çağrısı bir `runCatching` içinde olmalı ve başarısızlık *çökmeye* değil *yavaş yola* düşmeli.

`LIKE`'ı tek başına seçmemek için tek gerçek sebep: **her tuş vuruşunda tam tarama**, ve `isMinifyEnabled=false` + Room'un yokluğunda kazanç yalnızca 0,7 MB dex. 50k satırda 16 ms, 200k satırda 64 ms olur; "tüm geçmişi indeksle" senaryosu (bkz. §4) bu eşiği gerçekten aşar.

**KSP maliyeti (yükseltme karmaşıklığı, dürüstçe):** Room bugün repoda yok ve KSP de yok; Room eklemek `com.google.devtools.ksp` eklentisini getirir ve bu eklenti **Kotlin sürümüne kilitlidir** (`kotlin = "2.2.20"`, `gradle/libs.versions.toml:9`) — yani her Kotlin bump'ı KSP bump'ı da gerektirir. Ek olarak `arg("room.schemaLocation", …)` + şema dosyalarının commit'lenmesi. Bu, LibreTube'un ödediği bedeldir: `AppDatabase.kt:53` **version = 25**, `DatabaseHolder.kt:13-89` **8 elle yazılmış** + 10 otomatik migration; NewPipe türevi bir projede migration test dosyası **1 700 satırdan uzun** (`references/wizestream/app/src/androidTest/java/org/schabi/newpipe/database/DatabaseMigrationTest.kt`). İndeksi türetilebilir tutmak bu borcun en büyük parçasını siler.

---

## 2. Türkçe metin araması

Bu bölümün tamamı cihazda çalıştırıldı; aşağıdaki tablo `fts4aux` ile **indekslenen gerçek terimlerin** dökümüdür, tahmin değil.

### 2.1 `unicode61` Türkçede ne yapıyor (ölçüldü)

| Başlık | İndeksteki terim | Eşleşen sorgu | **Eşleşmeyen** sorgu |
|---|---|---|---|
| `Işık` | `isık` | `ışık`, `işık` | **`isik`** |
| `İyi` | `iyi` | `iyi`, `İyi` | — |
| `Kılıç` | `kılıc` | `kılıç` | **`kilic`** |
| `IĞDIR` | `igdir` | `igdir` | `ığdır` |
| `ÖĞÜN` | `ogun` | `ogun`, `öğün` | — |
| `Şişli` | `sisli` | `sisli`, `şişli` | — |
| `Güzel` | `guzel` | `guzel`, `güzel` | — |
| `ıspanak` | `ıspanak` | `ıspanak` | **`ispanak`** |

Özet: `unicode61` (varsayılan `remove_diacritics=1`) **büyük/küçük harfi** (`I→i`, `İ→i`) ve **Latin aksanlarını** (`ş→s`, `ğ→g`, `ü→u`, `ö→o`, `ç→c`) katlıyor. **Katlamadığı tek şey `ı` (U+0131) ↔ `i`.** Bunun sonucu tam olarak "arama çalışmıyor" hissidir: çocuk `kılıç` yazarsa bulur, ASCII klavyeyle `kilic` yazarsa bulamaz; `ışık` yazarsa bulur, `isik` yazarsa bulamaz. Türkçede `ı` çok sık geçtiği için bu, arama sonuçlarının **sessizce** boş dönmesi demek.

### 2.2 `tokenizer=icu` daha kötü (ölçüldü, sürpriz)

Platform SQLite'ta ICU tokenizer **mevcut** (`SQLITE_ENABLE_ICU` AOSP'de var, `libandroidicu.so`'yu dlopen ediyor; `CREATE … tokenize=icu` → OK). Ama Türkçede sonuç daha da kötü:

- `Şişli` için `sisli` **eşleşmiyor** (ICU aksanları silmiyor) — yalnız `şişli` eşleşiyor.
- `İstanbul` için `istanbul` **eşleşmiyor** (ICU `İ`'yi `i` + U+0307 olarak katlıyor, birleşik işaret token'da kalıyor).
- `Çocuk` için `cocuk` **eşleşmiyor**.

Yani ICU tokenizer hem aksan silmeyi bırakıyor hem de `İ`'yi bozuyor. **Kullanılmamalı.** (`FtsOptions.TOKENIZER_ICU` Room'da var; tuzak orada duruyor.)

### 2.3 JVM tarafındaki tuzak (JShell, OpenJDK 21.0.13.1, ölçüldü)

| İfade | Sonuç |
|---|---|
| `"İyi".lowercase(Locale.ROOT)` | `i̇yi` — **iki codepoint**: `[105, 775]` |
| `"İyi".lowercase(tr)` | `iyi` ✅ |
| `"Işık".lowercase(tr)` | `ışık` (ASCII `isik` sorgusuyla eşleşmez) |
| `"IĞDIR".lowercase(tr)` | `ığdır` |
| `Collator(tr).compare("i","ı")` | `1` (farklı) |
| `Collator(ROOT).compare("i","ı")` | `-1` (farklı) |

Bu, `toLowerCase(Locale.ROOT) + contains()` yaklaşımının **Türkçede bozuk** olduğu anlamına gelir: `İ` ile başlayan her kelime (`İstanbul`, `İyi`, `İçerik`, `İndir`…) küçük harfli sorguyla eşleşmez. Bu tam olarak `references/wizestream`'in yaptığı şey: `ContextualSearchHelper.java:34` ve `:44` — `toLowerCase(Locale.ROOT).contains(...)`, (**h**), `NoteSearch.kt` bunun üstüne kurulu. Gerçek dünyada bu tuzağa düşmüş bir uygulama var; biz düşmeyelim.

### 2.4 Çözüm: katlanmış gölge sütun + simetrik sorgu

**İndekslenen sütun** (`title_folded`) ve **sorgu** aynı fonksiyondan geçer. Fonksiyonun tam tanımı (prose, dil bağımsız):

1. `NFD` normalizasyonu uygula (precomposed harfleri taban + birleşik işarete ayır).
2. Unicode `\p{Mn}` (birleşik işaret) karakterlerinin **hepsini sil**.
3. `lowercase(Locale.ROOT)` uygula.
4. `ı` (U+0131) → `i` eşlemesini **açıkça** uygula.
5. (opsiyonel, ucuz) `ß→ss`, `œ→oe` — Türkçe için gerekmez.

Doğrulanmış çıktılar (JShell):

```
İyi     → iyi       Işık    → isik      ıspanak → ispanak
Kılıç   → kilic     IĞDIR   → igdir     Güzel   → guzel
Şişli   → sisli     ÖĞÜN    → ogun      Çocuk   → cocuk
```

Sonuç: çocuk `ışık`, `isik` ya da `ISIK` yazsın — üçü de `isik` olur ve `Işık Bir Uzay Macerası` bulunur. FTS tokenizer'ı katlanmış metinde ikinci kez katlama yapar ve bu **no-op** olur (zararsız, emniyet kemeri).

**Neden `remove_diacritics=2` kullanmıyoruz:** `2` seçeneği SQLite **3.27.0 (2019-02-07)** ile geldi (`sqlite.org/changes.html`); API 26 = 3.18.2, API 29 = 3.22.0 → **orada yok**. `2` yalnızca "tek codepoint'te birden çok aksan" hatasını düzeltir (`0x1ED9` gibi), Türkçede böyle bir harf yok. Varsayılan `=1` bırakılmalı. Cihazda ölçtüm: bilinmeyen tokenizer argümanları (modern SQLite'ta) sessizce yok sayılıyor, hata vermiyor — yani API 26'da da patlamayabilir `(unverified: 3.18.2'nin davranışı test edilemedi)`; ama "patlamaz" varsayımına sırtımızı dayamayız.

**Bedeli (dürüstçe):** `ı→i` katlaması ayrı Türkçe kelimeleri birleştirir: `sık` / `şık` / `sik`, `kır` / `kir`, `gül` / `gul`. Küçük, eğri bir çocuk korpusunda bu yanlış pozitifler nadirdir ve "yeni → eski" sıralaması baskın olduğu için pratikte görünmez. Eğer rahatsız ederse çözüm ikinci bir sütundur: `title_tr` (yalnız Türkçe küçük harf; `ı` korunur) ve `matchinfo` ile Türkçe birebir eşleşmeye ağırlık vermek. **v1 için gereksiz** — bir sütun + bir sıralama kuralı daha, ölçülebilir bir kazanç olmadan.

### 2.5 Sorgu kurma kuralları (bunlar olmadan arama yine kırılır)

1. Sorguyu **aynı** katlama fonksiyonundan geçir.
2. Katlanmış metinde yalnızca `[a-z0-9]+` parçalarını tut (katlama zaten ASCII ürettiği için bu, `"`, `*`, `-`, `NEAR`, `OR` gibi FTS operatörlerinin kullanıcı girdisinden **hiç** sızamaması demektir — ayrı bir kaçış katmanı gerekmez; bu, katlamanın hoş bir yan etkisi).
3. 2 karakterden kısa parçaları at (tek harf, korpusun yarısıyla eşleşir).
4. Parçaları `tok1* AND tok2*` olarak birleştir. **Sondaki `*` şart**: Türkçe eklemeli, `kılıçlar` → `kiliclar`, `kilic*` eşleşir; `kilic` eşleşmez.
5. Hiç parça kalmadıysa **sorgu çalıştırma**, "son videolar" durumunu göster.
6. Sıralama: `ORDER BY uploaded_at DESC, id DESC` (bkz. §3.3). `matchinfo` ile alaka sıralaması v1'de gereksiz; çocuk korpusunda "yeni olan üstte" beklenen davranış.

---

## 3. Şema

### 3.1 Dört soruyu da cevaplayan tablolar

| Soru | Sorgu yolu | Gerekli indeks |
|---|---|---|
| "allowlist kanallarımda ara" | `video_fts MATCH ? JOIN video ON video.id = video_fts.rowid` | FTS inverted index (`title_folded`) |
| "feed, yeniden eskiye" | `SELECT … FROM video ORDER BY uploaded_at DESC, id DESC LIMIT n` | `idx_video_feed(uploaded_at DESC, id DESC)` |
| "bu kanalın videoları" | `… WHERE channel_id = ? ORDER BY uploaded_at DESC, id DESC LIMIT n` | `idx_video_channel_feed(channel_id, uploaded_at DESC, id DESC)` |
| "bu videoId biliniyor mu, hangi kanalın?" | `SELECT channel_id FROM video WHERE video_id = ?` | `video_id` üzerinde **UNIQUE** (otomatik indeks) |

Tam DDL: §8 "Şema taslağı".

### 3.2 `VideoSummary` ne taşımalı

Bugünkü alanlar (`gate/.../ContentSource.kt:21-28`: `videoId`, `channelId`, `title`, `durationSeconds`, `thumbnailUrl`, `isShort`) indeksten **birebir** doldurulabilir:

| Alan | Kaynak (extractor) | Not |
|---|---|---|
| `videoId` | `StreamInfoItem.getUrl()`/id | PK |
| `channelId` | videonun **ait olduğu** kanal = sayfayı çektiğimiz kanal | `getUploaderUrl()`'dan **türetilmemeli** (başka kanalın içeriği çıkabilir) |
| `title` | `getName()` | gösterim için |
| `durationSeconds` | `getDuration()` (`StreamInfoItem.java:81`) | canlı yayında `-1` olabilir → `NULL` |
| `thumbnailUrl` | `getThumbnails()` | URL'yi **sakla**, resmi indirme |
| `isShort` | `isShortFormContent()` (`StreamInfoItem.java:140`) | **üç değerli** (`ContentSource.kt:27-34`): kanal akışı `lockupViewModel` yolundan geldiği için `false` "bilinmiyor" demektir → indekste `NULL` saklanmalı, `0` değil. Ayrıntı: ticket 05 §5 |
| `uploaded_at` | `getUploadDate()` → `DateWrapper` (`StreamInfoItem.java:124`) | **yaklaşık olabilir**: `DateWrapper.isApproximation()` (`DateWrapper.java:82`) |
| `uploaded_text` | `getTextualUploadDate()` (`:115`) | "3 yıl önce" — yaklaşıklığın kaynağı, saklanmalı |

### 3.3 `uploaded_at` yaklaşıklığı — sıralamanın gerçek problemi

Extractor'ın döndürdüğü tarih çoğu zaman **göreli** ("3 yıl önce") ve `isApproximation() == true`. Bu, 20 videonun aynı `uploaded_at` değerini alması demek. Çözüm:

- `uploaded_at` = yaklaşık epoch (yaklaşım bayrağıyla birlikte saklanır),
- `id` (AUTOINCREMENT) = **kabul sırası**, ve sayfa zaten yeniden eskiye geldiği için `id` sırası kanal içinde kronolojiktir,
- sıralama anahtarı **`(uploaded_at DESC, id DESC)`** → deterministik, kararlı, anahtar kümeli sayfalama (`WHERE (uploaded_at, id) < (?, ?)`, SQLite satır-değeri karşılaştırması 3.15+ → **API 26'da var**).

`OFFSET` kullanılmamalı: çocuk kaydırırken üste yeni video girerse `OFFSET` satır atlar/tekrarlar. Ölçüldü: keyset sayfası 0,05 ms.

### 3.4 İndeksler ve gerekçeleri

- `video(video_id)` **UNIQUE** — "bu video biliniyor mu" + upsert çakışma anahtarı + FTS dışı tek gerçek kimlik. Ölçülen maliyet: 50k'da 1 092 KiB.
- `video(channel_id, uploaded_at DESC, id DESC)` — kanal sayfası 0,06 ms.
- `video(uploaded_at DESC, id DESC)` — global feed, 0,05 ms.
- `channel(removed_at)` — **gerek yok**: kanal sayısı onlarca; tam tarama bedava. Gereksiz indeks eklemeyelim.
- FTS için `prefix=2,3` **gerekmedi**: öneki sorgular `prefix` indeksi olmadan da 5,9 ms (50k, 3 179 isabet). 200k satıra çıkarsak tekrar bakılır.

---

## 4. Backfill ve tazeleme

### 4.1 Bir sayfanın maliyeti

Extractor'ın kanal videosu sayfalaması: `getInitialPage()` + devam token'ı (`YoutubeChannelTabExtractor.java:120`, `:526`). Sayfa başına öğe sayısı InnerTube grid geleneğiyle **~30** `(unverified — bu oturumda canlı YouTube'a istek atılmadı; ticket 05 de aynı varsayımı yaptı)`; 100 olsaydı aşağıdaki sayılar 3'e bölünürdü, karar değişmez.

İki maliyet gerçeği ticket 05'ten (§3, §4, `path:line` orada):

1. **İlk sayfa bedava.** `ChannelInfo.getInfo()` kanal sayfasıyla birlikte videos sekmesinin ilk sayfasını da getirir; `VideosTabExtractor.onFetchPage()` no-op. Yani "en yeni ~30 video" = **1 istek**, ve backfill'in ilk sayfası kanal ekleme isteğine biner.
2. **Derine inmek paralelleştirilemez.** Aynı kanalda sayfalar zincirdir (token önceki yanıttan gelir). Tek paralellik ekseni **kanallar** — bu, 10 kanalı eklerken 10 eşzamanlı zincir demek; token bucket (aşağıda) tam bu yüzden gerekli.

| Hedef derinlik | ≈ istek | Not |
|---|---|---|
| 100 video | 4 | yeni eklenen kanal için "hemen bir şey görünsün" |
| **500 video** | **17** | **önerilen varsayılan** (ilk sayfa bedava → 16 ek istek) |
| 2 000 video | 67 | üst sınır (sert tavan); ticket 05 de 2 000'de ≈67 diyor |
| "hepsi" (5 000 video) | 167 | ⚠️ |
| "hepsi" (20 000 video, uploads listesi tavanı `(unverified)`) | 667 | ⚠️⚠️ |

### 4.2 Öneri

- **İlk doldurma: kanal başına 500 video** (17 istek), `index_target=500`. Kanal 500'den az videoya sahipse liste biter, `ready` erken gelir — doğru davranış.
- **Sert tavan 2 000**. Tavan aşılırsa indeks `ready` olur ve "daha eskisini indeksle" **yalnızca ebeveyn isterse** çalışır (ileri bir sürüm; v1'de yok).
- **Tazeleme: sayfa 1, kanal başına günde en fazla 1 kez**, uygulama açılışında ve yalnızca `last_refresh_at` 12 saatten eskiyse. **İlk bilinmeyen `videoId`'de dur** (upsert `ON CONFLICT DO NOTHING`) — tipik bir gün 1 istek/kanal. **Daha ucuz bir yol var:** ticket 05 §6, kanal RSS feed'ini (`YoutubeFeedExtractor`) "güncel tut" için öneriyor — 1 istek, son ~15 öğe, devam token'ı yok, sayfa zinciri yok. **RSS tercih edilmeli**; sayfa 1 yalnızca RSS boş/bozuksa yedek.
- **Zamanlanmış WorkManager işi YOK.** Akranlar da yapmıyor: NewPipe içerik tazelemeyi `FeedLoadManager`/`FeedLoadService` ile ön planda yapıyor, `PeriodicWorkRequest` yalnızca bildirimler için (`references/newpipe/.../local/feed/service/FeedLoadManager.kt:37`, `.../notifications/NotificationWorker.kt:13-14`). LibreTube de aynı ayrımı yapıyor (`NotificationHelper.kt:57`). WorkManager'ı içerik indeksine bağlamak Doze'ta yarım kalan işler ve pil şikâyeti getirir; kazanç sıfır (ebeveyn yokken indeks taze olmasa da olur).
- **Token bucket:** global olarak **1 istek / 2 s**, saatte **60** istek tavanı, günde **300** istek tavanı. `429`/`5xx` → üstel geri çekilme (2 s → 4 s → … → 5 dk), 3 denemeden sonra kanal `error` durumuna düşer, **asla sonsuz döngü yok**.
- **Budget gerekçesi:** 10 kanal × (17 istek bir kez) = 170 istek toplam; günlük tazeleme 10 istek. Bir oynatma zaten ~6 istek (`docs/research/extractor-spike.md`, "istek başına 6 HTTP çağrısı"). Yani **günlük 300 tavan, normal kullanımın çok üstünde ve bir ev için ölçülü**.

### 4.3 "Her şeyi indeksle" neyi kırar

1. **En kritik olan:** kanal sayfalaması, oynatmanın kullandığı **aynı InnerTube yüzeyi**. Yüzlerce istek lik bir patlama, yalnızca indeksi değil **oynatmayı da** bozar (429/IP işareti). Bu, ADR-0003'ün "kırılgan `search` endpoint'ine bağımlılığı azalt" gerekçesini tersine çevirir: indekslemeyi açgözlü yaparsak, kırılganlığı arama endpoint'inden *kanal* endpoint'ine taşımış oluruz. Sınırlı backfill bunu engeller.
2. **Zaman:** 1 istek/2 s ile 5 000 video = ~5,5 dakika kesintisiz; tablette ekran kapanınca süreç ölür, iş yeniden başlar → **hiç bitmez**.
3. **Disk:** 100k satır ≈ 19 MB (ölçümden doğrusal). Kabul edilebilir, ama FTS `rebuild` süresi ve ilk açılış maliyeti büyür.
4. **Değersiz iş:** günde 5 video yükleyen bir kanalın 3 yıl öncesi, bir çocuğun arama kutusundan pratikte hiç ulaşılmayan kısımdır.

### 4.4 Kesilen backfill'i devam ettirme

- `index_cursor` **opak devam token'ı** olarak saklanır ama **güvenilmez**: token'lar süresi dolan, sunucu tarafında değişen string'ler. Kural: token'ı `> 6 saat` sonra kullanma; kullanılamıyorsa **baştan yürü** ve bilinen `video_id`'leri atla (`ON CONFLICT DO NOTHING`, `indexed_count`'u yeniden hesaplama — `COUNT(*) WHERE channel_id=?`).
- Baştan yürüme maliyeti: 17 istek, tek seferlik, tavanlı. Kabul edilebilir; **tam olarak bu yüzden derinlik 500'de tutulmalı** — 667 istekli bir yürümeyi baştan yapmak kabul edilemez.
- Kalıcı durum: `index_state`, `indexed_count`, `index_cursor`, `index_started_at`, `index_error`. `ready` **yalnızca** hedefe ulaşınca veya liste tükenince yazılır; istisna durumunda asla.
- Idempotens: aynı sayfayı iki kez indekslemek satır sayısını değiştirmez (`video_id` UNIQUE).

---

## 5. "İndeksleniyor" durumu

### 5.1 Durum makinesi

```
          (ebeveyn kanal ekler)
                   │
                   ▼
              ┌─────────┐   ilk istek atıldı    ┌────────────┐
              │ pending │ ────────────────────► │  indexing  │
              └─────────┘                       └────────────┘
                   ▲                              │        │
     (yeniden ekle)│                    hedef/liste bitti  hata (n deneme)
                   │                              │        │
              ┌─────────┐                        ▼        ▼
              │ removed │◄── (ebeveyn çıkarır) ┌──────┐ ┌───────┐
              └─────────┘                      │ ready│ │ error │
                                               └──────┘ └───────┘
                                                    │        │
                                          sonraki tazeleme ─┘
```

`removed` = `removed_at IS NOT NULL`; satır silinmez (bkz. §6).

**Adlandırma uyarısı:** ticket 05 §6 aynı makineyi `İLK_SAYFA / DOLDURULUYOR(n) / HAZIR / HATA` olarak adlandırıyor. İki ayrı sözlük üretmeyelim — ticket 05'in adları ekran metnine daha yakın; şema `index_state` bunlarla eşleşmeli (`pending`→`İLK_SAYFA`, `indexing`→`DOLDURULUYOR`, `ready`→`HAZIR`, `error`→`HATA`).

### 5.2 Dürüstçe ne raporlanabilir

| Raporlanabilir | Neden |
|---|---|
| **`indexed_count`** | Bizim saydığımız satır sayısı. Kesin. |
| **`index_target`** (plan) | Bizim parametremiz. Kesin. |
| `index_state` | Yukarıdaki makine. Kesin. |
| `last_success_at` | Kesin. |
| ❌ **"kanalın toplam video sayısı"** | **Yok.** `ChannelInfo`'da video sayısı erişeni yok (`ChannelInfo.java:195-245`: yalnızca `getSubscriberCount`, `getDescription`, `getTabs`, `getTags`…) ve ticket 05 §7 bağımsız olarak aynı sonuca vardı. Sayı header metadata'sında **var** ama extractor onu ayrıştırmıyor: `YoutubeChannelExtractor.java:283-299` yalnızca `metadataParts[0]`'ı (abone sayısı) okuyor, `[1]`'i (video sayısı) atıyor — ve o değer de yerelleştirilmiş bir insan string'i ("1,2 B video"). Ayrıca `ListExtractor.java:22,34` `ITEM_COUNT_UNKNOWN=-1` ve `ITEM_COUNT_MORE_THAN_100=-3` sabitlerini tam bu belirsizlik için tanımlıyor. |
| ❌ yüzde | Yukarıdakinin sonucu. "412 / 500" **plan** yüzdesi olabilir; "412 / 3 000" **yalan** olur. |

**UI kuralı:** `indeksleniyor · 412 video` + plana göre ilerleme. "Kanalın %14'ü" **asla**.

### 5.3 "İndeks boş" ile "sonuç yok" ayrımı (ticket maddesi)

İki bayrak yeter: `SELECT COUNT(*) FROM video` (indekste hiç video var mı) ve `SELECT COUNT(*) FROM channel WHERE removed_at IS NULL AND index_state IN ('pending','indexing')`.

| indekste video | indekslenen kanal var | Gösterilecek |
|---|---|---|
| 0 | >0 | "Kanallar hazırlanıyor — birkaç dakika" (arama devre dışı, **"sonuç yok" değil**) |
| 0 | 0 | "Henüz kanal eklenmedi" (ebeveyn moduna yönlendir) |
| >0 | herhangi | arama açık; 0 isabette: "**N videoda** sonuç yok" — N = `COUNT(*)`, dürüst ve bedava |

Bu üç durum ticket'ın "indeks henüz boşken arama 'sonuç yok' ile karışmayan doğru bir durum gösterir" maddesini karşılar ve **tek bir `COUNT(*)`** ile kurulur.

---

## 6. Kanal çıkarıldığında ne olur

### 6.1 Öneri: videoları **sil**, kanal satırını **tombstone** olarak bırak

Tek transaction içinde:

1. `channel` satırı: `removed_at = now`, `index_state = 'removed'`.
2. `DELETE FROM video WHERE channel_id = ?` (FTS trigger'ları indeksi kendiliğinden temizler).
3. `DELETE FROM <downloads> WHERE channel_id = ?` **değil** — ADR-0001 gereği dosya kalabilir; ama oynatma kapıdan geçemez.

Kanal satırını **silmeme** sebebi: (a) denetim kaydında (user story 36) "şu kanal çıkarıldığı için reddedildi" yazılabilsin, (b) kanal yeniden eklendiğinde ad/avatar hazır olsun. **Kritik olan, güvenlik açısından önemli silmenin türetilmiş tabloda (video) olması:** kanal satırı yanlışlıkla bir sorguya sızarsa elinde **hiç video yok**, yani sızacak içerik yok.

### 6.2 Alternatiflerin hatası

- **Filtrele (`WHERE channel.removed_at IS NULL`)**: ADR-0001'in *reddettiği* desenin ta kendisi — "listeyi UI'da filtrele"nin SQL sürümü. Doğru çalışması, `video`'yu okuyan **her** sorgunun o JOIN'i ve o `WHERE`'i taşımasına bağlıdır. Yeni bir içerik yolu (öneriler, indirmeler, "izlemeye devam et", derin bağlantı) ekleyen her geliştirici bunu bir kez unutur ve **sessiz bir kaçak** olur. Silmede böyle bir unutkanlık mümkün değildir: satır yoksa sonuç da yok. ADR-0001'in cümlesi birebir: *"Kapıyı atlayan yol bir bug'dır, bir özellik değil"* — filtre, kapıyı atlamayı **kolaylaştırır**.
- **`deleted=1` işaretle**: aynı sorun, üstelik satırlar diskte kalır ve `MATCH` onları yine bulur (FTS trigger'ı silmez, `UPDATE`'i indeksler) → aramada "hayalet" sonuç: dokununca kapıda reddedilen bir video. En kötü UX + en kötü güvenlik duruşu.
- **Hiç dokunma**: ADR-0001'i doğrudan ihlal (geri alınmış izin aramada yaşamaya devam eder).

### 6.3 Sektördeki örnek

LibreTube tam olarak bunu yapıyor: `SubscriptionsFeedDao.kt:31` `deleteAllExcept(channelIds)` ve bunu abonelik listesi değiştiğinde çağırıyor (`LocalFeedRepository.kt:63`). Yani "yerel video önbelleğinden kanalı çıkarmak = satırları silmek" yerleşik bir desen.

### 6.4 ADR-0001 ile etkileşim: indirmeler çevrimdışıyken

ADR-0001: *"Çevrimdışı bir video, kanalı allowlist'ten çıkarıldığında oynatılamaz hale gelir."* Çevrimdışıyken bu karar **ağdan verilemez**. Bu yüzden:

- `download` kaydı **kendi `channel_id`'sini** taşımalı (indirme anında yazılır) — böylece "kanal çıkarıldı" mesajı verilebilir,
- ya da kapı indekse bakar ve "bilinmiyor" alır → **reddeder** (fail-closed).

İkisi de reddeder; birincisi daha iyi mesaj verir. Tavsiye: **ikisi birden** — indirme kaydında `channel_id` var, ve kapı yine de indeksten teyit arar (indirme kaydı bozulursa fail-closed).

---

## 7. `videoId → channelId` haritası kapının yetkili kaynağı olmalı mı?

**Evet — ama "izin" değil, "harita" olarak.** Yetki `PolicyEngine`'de kalır (`PolicyEngine.kt:51,57`); indeks yalnızca *hangi kanalın sahibi olduğunu* söyler. Bu ayrım, fail-closed kuralını tek yerde tutar.

### 7.1 Bugünkü durum

`GatedContentSource.streams()` önce `delegate.streams(video)` çağırıyor, sonra `streams.channelId` ile karar veriyor (`GatedContentSource.kt:39-49`). Yani:

- her oynatma için **fazladan** bir kanal çözümlemesi (zaten stream çekiliyor, ama karar ondan **sonra** veriliyor),
- **bilinmeyen/allowlist dışı bir videoId için bile ağ isteği** atılıyor — yani "reddedildi" cevabı bir istek bırakıyor (user story 29/30 bunu "hiçbir yoldan" diye tarif ediyor; niyet isteksiz ret),
- **çevrimdışı hiç karar verilemiyor** → indirilmiş bir video, kanal çıkarıldıktan sonra uçakta oynatılabilir hale geliyor. **Bu, ADR-0001'in bugünkü bir boşluğu.**

### 7.2 Önerilen karar akışı

**Kritik asimetri:** indeks **ret** için yetkilidir, **izin** için değil. İndeksin "allowlist'te" demesiyle oynatma başlamaz; ağ cevabı ve çapraz kontrol şarttır. Bu yüzden bu akış ticket 05'in "`channelId` her zaman oynatıcı yanıtından alınmalı" kuralını **bozmaz**, onu hızlandırır.

```
gate.streams(videoId):
  row = index.owner(videoId)                       # indeksli tek lookup, ~0.01 ms
  if row != null && row.verified:                  # teyitli sahip (oynatma yanıtından öğrenilmiş)
      if engine.decide(videoId, row.channelId) == ret:
          → ContentDenied(videoId, reason)         # HİÇ ağ isteği yok  (story 29/30)
      # allowlist'te olsa bile ağ cevabı olmadan oynatma yok:
      streams = delegate.streams(videoId)
      if streams.channelId != row.channelId → ContentDenied(videoId, Mismatch)
      return streams

  if ağ yok → ContentDenied(videoId, UnknownChannel)          # fail-closed (offline)
  streams = delegate.streams(videoId)                          # tek yetkili kaynak
  if engine.decide(videoId, streams.channelId) == ret → ContentDenied(videoId, reason)
  index.rememberVerified(videoId, streams.channelId)            # geri yazma: izin değil, olgu
  return streams
```

`row != null` **ama `verified == 0`** ise (sahip yalnızca kanal listesinden biliniyor) akış ağa gider — çünkü ticket 05 §7'nin gösterdiği gibi liste atfı ortak yayınlarda yanlış olabilir ve yanlış atıf, hızlı-ret yolunda **yanlış ret** üretirdi. Teyit, ilk oynatmada kazanılır; çocuğun tekrar tekrar denediği video (story 29/30) o noktadan sonra isteksiz reddedilir.

### 7.3 Neden güvenli

- **`videoId → channelId` YouTube'da değişmez.** Bir video başka kanala taşınamaz; silinebilir, ama o zaman `streams()` zaten başarısız olur. Dolayısıyla bayat bir harita **yanlış izin** üretemez — en kötü ihtimalle "silinmiş video" olur.
- **Tek gerçek risk hatalı yazımdır.** Bu yüzden `verified` bayrağı yalnızca **oynatıcı yanıtından** yazılır; kanal listesinden gelen satır `verified=0` kalır ve hızlı-ret yolunu kullanamaz. `related()` sonuçlarından **asla** yazılmaz (orada başka kanalların videoları vardır). Çapraz kontrol (`streams.channelId != row.channelId` → ret) ikinci savunma hattıdır.
- **Çevrimdışı karar** ancak yerel haritayla mümkün — yani ADR-0001'in indirme maddesi *pratikte* bu haritayı zorunlu kılıyor.

### 7.4 Ödünleşim (dürüstçe)

- **İndekste olmayan ama izinli bir video** (yeni yüklenmiş, paylaşılan link) çevrimdışıyken reddedilir. Çevrimiçiyken bir istek pahasına çalışır. Bu bir regresyon değil: bugün de çevrimdışı çalışmıyor.
- **"Reddetmek için bir istek"** davranışı tamamen kalkmıyor; `verified=1` satırlar için kalkıyor. Bilinmeyen bir videoId (ör. çocuğun elle yazdığı rastgele bir id) hâlâ 1 istek harcatır. İstenirse "bilinmeyen = çevrimiçiyken de reddet" katı modu eklenebilir; ama o zaman ebeveynin paylaştığı yeni bir link çalışmaz. **Tavsiye: katı mod yok** — çünkü ağ cevabı indeksten *daha az* güvenilir değil, ikisi de aynı olgunun kaynağı.
- **Geri yazma** indeksi kendiliğinden büyütür (kapıdan geçen her video). Bu istenen davranış: indeks hem arama hem kapı için zamanla daha eksiksiz olur.

### 7.5 Denetim kaydı

Reddin **nereden** geldiği (`index` / `network` / `offline`) `policy_audit` tablosuna yazılmalı. Bu, user story 36'yı karşılar ve §7'nin gerçekten çalıştığının kanıtıdır: "son 30 günde kaç reddin kaçı istek atmadan verildi" ölçülebilir bir metrik olur.

### 7.6 ticket 05 ile uzlaşma (önemli)

`docs/research/ticket-05-channels.md` §7 şöyle diyor: *"`streams()` kuralı: `channelId` oynatıcı yanıtından (`getUploaderUrl()`) alınmalı, indeksteki satırdan **değil**"*. İlk okuyuşta bu, yukarıdaki öneriyle çelişiyor görünüyor. **Çelişmiyor**, çünkü ikisi farklı yönleri koruyor:

| | ticket 05 kuralı | yukarıdaki öneri |
|---|---|---|
| Neyi korur | **izin** yönü: yanlış atıf yüzünden allowlist dışı içerik oynamasın | **ret** yönü: allowlist dışı video için istek atılmasın, çevrimdışı karar verilebilsin |
| İndekse güvenilen karar | yok | yalnız `deny` |
| Ağ cevabı şart mı | **evet** | **evet** (allowlist'te olsa bile) |

Ticket 05'in korktuğu senaryo "liste öğesi yanlış kanala yazılmış, oynatma izin verilmiş" — bu, indeksin *izin* kaynağı olmasıyla olur ve §7.2 bunu açıkça yasaklıyor (`verified` + çapraz kontrol). Benim eklediğim kazanç yalnızca **ret** yolunda: reddedilecek bir video için hiç istek atmamak ve çevrimdışıyken karar verebilmek. İkisi birleşince: **izin daima ağdan, ret önce yerelden.**

Bunun pratik sonucu: `download` senaryosu (ADR-0001) artık çalışır — kanalı çıkarılmış bir indirme, uçakta reddedilir (ağ yok → `verified` satır varsa hızlı ret; yoksa `unknown` → ret).

---

## 8. Şema taslağı (SQL + prose)

> Room karşılıkları: `@Entity` + `@Index` + `@Fts4(contentEntity=…)`. Aşağısı SQLite'ın gerçekte göreceği şey.

```sql
-- ---------------------------------------------------------------------------
-- Allowlist + indeksleme durumu. Tombstone: removed_at NULL değilse kanal
-- allowlist'te DEĞİLDİR. Bu tablo tek başına içerik sunamaz (videolar silinir),
-- dolayısıyla yanlışlıkla okunması bir kaçak üretmez.
-- ---------------------------------------------------------------------------
CREATE TABLE channel (
    channel_id      TEXT PRIMARY KEY,              -- 'UC' + 22 karakter
    name            TEXT NOT NULL,
    avatar_url      TEXT,
    handle          TEXT,                          -- ebeveynin yapıştırdığı @handle/URL
    added_at        INTEGER NOT NULL,
    removed_at      INTEGER,                       -- NULL = allowlist'te

    index_state     TEXT NOT NULL,                 -- 'pending'|'indexing'|'ready'|'error'|'removed'
    index_target    INTEGER NOT NULL DEFAULT 500,  -- plan (500 varsayılan, 2000 tavan)
    indexed_count   INTEGER NOT NULL DEFAULT 0,
    index_cursor    TEXT,                          -- opak devam token'ı (>6h sonra güvenilmez)
    index_started_at INTEGER,
    index_error     TEXT,
    last_refresh_at INTEGER,
    last_success_at INTEGER
);

-- ---------------------------------------------------------------------------
-- İndeksin tek içerik tablosu. FTS bunun ÜZERİNE kurulu (harici içerik).
-- ---------------------------------------------------------------------------
CREATE TABLE video (
    id            INTEGER PRIMARY KEY,             -- = FTS docid; aynı zamanda kabul sırası
    video_id      TEXT NOT NULL UNIQUE,            -- 'dQw4w9WgXcQ'
    channel_id    TEXT NOT NULL
                  REFERENCES channel(channel_id) ON DELETE CASCADE,
    title         TEXT NOT NULL,                   -- gösterim (orijinal)
    title_folded  TEXT NOT NULL,                   -- arama (NFD→\p{Mn} sil→lower(ROOT)→ı→i)
    duration_s    INTEGER,                         -- NULL = canlı/ bilinmiyor
    thumbnail_url TEXT,
    uploaded_at   INTEGER NOT NULL,                -- yaklaşık epoch saniye
    uploaded_text TEXT,                            -- '3 yıl önce' (yaklaşıklığın kaynağı)
    uploaded_precise INTEGER NOT NULL DEFAULT 0,   -- DateWrapper.isApproximation()==false ise 1
    is_short      INTEGER,                         -- NULL = bilinmiyor (ContentSource.kt:27-34); 0 ≠ "değil"
    owner_verified INTEGER NOT NULL DEFAULT 0,     -- 1 = sahip OYNATMA yanıtıyla teyit edildi (§7.2)
    first_seen_at INTEGER NOT NULL,
    last_seen_at  INTEGER NOT NULL
);

-- Feed, yeniden eskiye (alaka yok, kronoloji var). id tie-breaker:
-- yaklaşık tarihler çakışır, id çakışmaz ve sayfa zaten yeniden eskiye gelir.
CREATE INDEX idx_video_feed          ON video(uploaded_at DESC, id DESC);
CREATE INDEX idx_video_channel_feed  ON video(channel_id, uploaded_at DESC, id DESC);

-- ---------------------------------------------------------------------------
-- Türetilmiş tam metin indeksi. Harici içerik: metnin ikinci kopyası yok (50k'da
-- ~1 MB'a karşı ~5,4 MB). Şema değişirse: DROP + CREATE + rebuild (50k'da 0,04 s).
-- Room bunu contentEntity ile kurar ve senkron trigger'larını kendisi yaratır.
-- ---------------------------------------------------------------------------
CREATE VIRTUAL TABLE video_fts USING fts4(
    content        = 'video',
    title_folded,
    tokenize       = unicode61          -- varsayılan remove_diacritics=1; '=2' API 30+ gerektirir
);
-- kurulum onarımı:  INSERT INTO video_fts(video_fts) VALUES('rebuild');

-- ---------------------------------------------------------------------------
-- Denetim kaydı (user story 36). Kararın kaynağı ayrıca saklanır: indeks mi,
-- ağ mı, çevrimdışı mı. Bu, §7'nin ölçülebilir kanıtıdır.
-- ---------------------------------------------------------------------------
CREATE TABLE policy_audit (
    id         INTEGER PRIMARY KEY,
    at         INTEGER NOT NULL,
    video_id   TEXT NOT NULL,
    channel_id TEXT,                            -- bilinmiyorsa NULL
    decision   TEXT NOT NULL,                   -- 'allowed' | 'denied'
    reason     TEXT NOT NULL,                   -- DenyReason adı
    decided_by TEXT NOT NULL                    -- 'index' | 'network' | 'offline'
    -- NOT: günlük budama (ör. 5000 satır) gerekir; sınırsız büyümesin.
);
CREATE INDEX idx_audit_at ON policy_audit(at DESC);
```

**Sorgular (DAO kontratı):**

```sql
-- arama: allowlist dışı kanal imkânsız, çünkü o kanalın videoları yok
SELECT v.video_id, v.channel_id, v.title, v.duration_s, v.thumbnail_url, v.is_short, v.uploaded_at
FROM video_fts f JOIN video v ON v.id = f.rowid
WHERE video_fts MATCH ?                 -- 'kilic* AND cocuk*'  (katlanmış, * ekli)
ORDER BY v.uploaded_at DESC, v.id DESC
LIMIT 30;
```

```sql
-- feed (global) — keyset
SELECT * FROM video
WHERE (uploaded_at, id) < (?, ?)
ORDER BY uploaded_at DESC, id DESC LIMIT 30;

-- kanal sayfası
SELECT * FROM video WHERE channel_id = :id
ORDER BY uploaded_at DESC, id DESC LIMIT 30;

-- kapının harita sorgusu (hızlı ret yolu yalnız owner_verified=1 ise)
SELECT channel_id, owner_verified FROM video WHERE video_id = :videoId;   -- UNIQUE indeks
```

**Room notları (doğrulanmış):**

- FTS entity'sinin `@PrimaryKey`'i `rowid` adında ve INTEGER olmalı (`room-common:2.8.5`, `Fts4.kt:29-35`). `contentEntity` verildiğinde yazma **içerik tablosuna** yapılır, indeks trigger'larla güncellenir (`Fts4.kt:93-116`).
- `@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)`, `tokenizerArgs = ["remove_diacritics=1"]` (varsayılan; açıkça yazmak ucuz belge).
- `@Fts4(prefix = [2,3])` **gerekmedi** (bkz. §3.4).
- Room `minSdk 23` istiyor (`room-runtime-2.8.4` manifesti) → 26'da sorun yok.
- `ON DELETE CASCADE` için `PRAGMA foreign_keys=ON` gerekir. Room açıyor olsa da **cascade'e güvenme**: kanal çıkarmada `DELETE FROM video WHERE channel_id=?` cümlesini açıkça, aynı transaction'da yaz. (Room'un bu pragma'yı hangi yolda açtığı bu oturumda doğrulanmadı `(unverified)`.)
- Migration stratejisi: **indeks türetilmiş** → indeks şeması değişince `DROP TABLE video_fts` + yeniden kur + `rebuild`; `video` tablosu için normal `Migration`. Bu, LibreTube'un 25 sürümlük migration yükünü indeks tarafında tekrarlamamak demek.

**Test edilebilirlik (spec'in 3. seam'i):**

- **Katlama fonksiyonu + MATCH sorgusu kurucu** → saf Kotlin, **JVM testi**, Android yok. Ticket'ın "indeks şeması ve güncelleme stratejisi testlerle doğrulanır" maddesinin büyük kısmı burada karşılanır (katlama tablosu: `İ/I/ı/i`, `ş/ğ/ü/ö/ç`, operatör enjeksiyonu, boş sorgu).
- **DAO/repository** → `Room.inMemoryDatabaseBuilder`. Bu **Android gerektirir**: ya `androidTest` (cihaz) ya Robolectric. Robolectric'in SQLite'ının FTS4 `unicode61` içerdiği doğrulanmadı `(unverified)`.
- **Bir tane cihaz testi şart** ve tam da crux'u kanıtlar:
  `SELECT sqlite_version()`, `CREATE VIRTUAL TABLE t USING fts4(x, tokenize=unicode61)`, `INSERT 'Kılıç'`, `MATCH 'kilic'` → 0 satır (katlamasız), `MATCH 'kılıç'` → 1 satır. Bu assertion bir OEM cihazında patlarsa `LIKE` yedek yoluna düşüldüğünü de doğrular.

---

## 9. eytb için öneri

1. **`:data-index` modülü aç** (saf Kotlin arayüz `VideoSearchIndex` + Room implementasyonu `:app` içinde). Arayüz `VideoSummary` döndürsün; Room tipleri modül sınırını geçmesin. Gerekçe: `PolicyEngine`'in Android'siz test edilebilirliği korunsun (spec, test kararları §1-3).
2. **Room 2.8.5 + KSP** ekle. `room.schemaLocation` commit'lensin. `:data-extractor`'a dokunma.
3. **FTS kararı: `@Fts4` + `unicode61` + `title_folded` gölge sütunu + `contentEntity`.** FTS5'i *şimdi* gündeme getirme; gerekçe: platform SQLite'ta modül yok, Room'da annotation yok, gömülü SQLite iki ABI'de +2,4 MiB. FTS5'i ileride yalnızca "alt dize/triram araması şart" olursa yeniden değerlendir.
4. **Katlama fonksiyonu tek yerde** (`object TurkishFold`) ve **hem yazma hem sorgu** yolunda aynı fonksiyon. Fonksiyonun çıktısı yalnızca `[a-z0-9 ]` olmalı; bu, FTS operatör enjeksiyonunu yapısal olarak imkânsız kılar. Birim testi: 20+ gerçek Türkçe başlık üzerinde tablo testi.
5. **Sorgu kurucu**: katla → `[a-z0-9]+` parçala → 2 karakterden kısa at → `tok*` ve `AND` ile birleştir → boşsa sorgu çalıştırma. `Cursor`/`Flow` ile 200–300 ms debounce.
6. **Backfill: 500 varsayılan, 2 000 tavan, global 1 istek/2 s + 300 istek/gün.** Tazeleme yalnızca uygulama açılışında, kanal başına 12 saatte bir, ilk bilinen `videoId`'de dur. **WorkManager ile zamanlanmış içerik tazeleme yok.**
7. **Kesintiyi devam ettirme**: `index_cursor` + `indexed_count` + `index_state`; token 6 saatten eskiyse baştan yürü ve `ON CONFLICT DO NOTHING` ile idempotent kal. `ready` yalnızca hedefe/liste sonuna ulaşınca.
8. **Durum gösterimi**: `indeksleniyor · 412 video` (plan yüzdesi serbest, kanal toplamı **yasak**). Arama ekranı üç durumu ayırsın: "hazırlanıyor" / "kanal yok" / "N videoda sonuç yok".
9. **Kanal çıkarma = satır silme.** `channel.removed_at` tombstone kalır, `video` satırları silinir, hepsi tek transaction. `policy_audit`'e `decided_by='index'` ile ret yazılır. `download` kaydı `channel_id` taşısın ki çevrimdışı mesaj doğru olsun.
10. **Kapıyı indekse bağla** (§7.2 akışı): `verified=1` + allowlist dışı → **isteksiz ret**; `verified=1` + allowlist içi → çek + `channelId` çapraz kontrolü; `verified=0` → çek ve sonucu **teyitli olarak** yaz; bilinmeyen + çevrimdışı → ret; bilinmeyen + çevrimiçi → ağdan öğren + teyitli yaz. `GatedContentSource.streams()` bu yüzden `VideoIndex` (veya `ChannelLookup`) bağımlılığı almalı — **`ContentSource` arayüzünü değiştirmeden**, dekoratöre ikinci bir bağımlılık olarak. Bu, `GatedContentSourceTest`'in "allowlist dışı video delegate'e hiç ulaşmaz" iddiasını indeksten gelen yolla da test edilebilir kılar.
11. **`streams()` öncesi fazladan isteği öldür** ama `delegate.streams()`'i kaldırma: adres zaten gerekiyor. Kazanç, *ret* yolunda tamamen sıfır istek.
12. **CI**: mevcut headless canary'e (`:canary`) bir "kanal sayfası bir kez çekilip ≥1 `videoId` üretiyor mu" kontrolü ekle — indeksin extraction yüzeyi bozulduğunda ilk kırmızı orada yansın.

---

## 10. Açık sorular

1. **Sayfa boyutu kaç?** ~30 varsayıldı (InnerTube grid geleneği). Gerçek sayı ölçülürse 500'lük hedefin istek maliyeti 3× değişebilir. Ölçüm: tek bir kanalın ilk 3 sayfasını çekip öğe say.
2. **Uploads **playlist** yolu daha ucuz mu?** `UU…` playlist'i sayfa başına 100 öğe döndürüyorsa backfill 5× ucuzlar. `(unverified)` — `YoutubePlaylistExtractor` ile bir spike'a değer.
3. **`ı→i` birleştirmesi rahatsız edici mi?** `sık/şık/sik`, `kır/kir`. Küçük korpusta görünmez sanıyorum; gerçek başlıklarla ölçülmeli. Çözüm hazır: ikinci `title_tr` sütunu + ağırlık.
4. **Kanal adıyla arama ayrı sonuç grubu mu?** Çocuk "Blippi" yazarsa kanalın kendisi mi listelensin? `channel.name_folded` üzerinde `LIKE` (onlarca satır, bedava) yeterli; ürün kararı.
5. **`policy_audit` budama politikası** (satır sayısı? gün?) ve ebeveyn modunda gösterimi — ticket 04/05'in konusu, burada yalnızca tablo önerildi.
6. **Robolectric'in SQLite'ı FTS4 `unicode61` içeriyor mu?** İçeriyorsa DAO testleri emülatörsüz koşar; içermiyorsa `androidTest` gerekir. Ölçülmedi.
7. **Kanal çıkarıldığında indirme dosyası silinsin mi?** ADR-0001 "oynanamaz hale gelir" diyor, "silinir" demiyor (diski çocuk yönetiyor, story 26). Bu bir ürün kararı; indeks açısından fark etmez.
8. **`remove_diacritics=2` API 26'da (SQLite 3.18.2) `CREATE VIRTUAL TABLE`'ı kırıyor mu, yoksa yok sayılıyor mu?** Modern SQLite yok sayıyor (ölçüldü); 3.18.2 doğrulanamadı. Zaten `=2` kullanmıyoruz, ama bilinse iyi olur.
9. **Birden çok ABI'de gömülü SQLite** yalnızca `arm64-v8a` paketlenirse +1,25 MiB'a iner (play store yok, APK elle dağıtılıyor). FTS5 ileride gerekirse bu pazarlık yeniden açılır.

---

## 11. Kanıt dizini

**Bu repoda ölçülen/okunan**
`app/build.gradle.kts:16,25` · `gradle/libs.versions.toml:8-9` (Room/KSP yok) · `build.gradle.kts:1-6` · `settings.gradle.kts:29` · `gate/.../ContentSource.kt:11-35,58-62,81,87` · `gate/.../GatedContentSource.kt:39-49` · `policy/.../PolicyEngine.kt:51,57` · `policy/.../Types.kt:5,13` · `docs/adr/0001`, `docs/adr/0003` · `.scratch/eytb-v1/issues/06-yerel-arama-indeksi.md` · `docs/research/extractor-spike.md:8` (oynatma başına 6 istek) · `docs/research/ticket-05-channels.md` (§3 ilk sayfa bedava, §4 sayfa zinciri paralelleştirilemez, §5 `isShort` üç değerli, §6 RSS + durum adları, §7 oynatıcı yanıtı kuralı)

**`references/` (salt okunur)**
`newpipeextractor/.../ListExtractor.java:22,34` (`ITEM_COUNT_UNKNOWN`, `ITEM_COUNT_MORE_THAN_100`) · `.../channel/ChannelInfo.java:195-245` (video sayısı yok) · `.../services/youtube/extractors/YoutubeChannelExtractor.java:283-299` (metadata `[1]` = video sayısı okunmuyor) · `.../stream/StreamInfoItem.java:81,115,124,140` · `.../localization/DateWrapper.java:82` (`isApproximation`) · `.../services/youtube/extractors/YoutubeChannelTabExtractor.java:120,526` · `.../YoutubeStreamInfoItemExtractor.java:434-459` (`isShort`)
`libretube/gradle/libs.versions.toml:22` (room 2.8.4) · `libretube/.../db/AppDatabase.kt:53` (version 25) · `.../db/DatabaseHolder.kt:13-89` (8 elle migration) · `.../db/dao/SubscriptionsFeedDao.kt:31` · `.../repo/LocalFeedRepository.kt:63` · `.../helpers/NotificationHelper.kt:57`
`newpipe/.../local/feed/service/FeedLoadManager.kt:37` · `.../notifications/NotificationWorker.kt:13-14`
`wizestream/.../local/search/ContextualSearchHelper.java:34,44` (`Locale.ROOT` tuzağı) · `.../local/search/NoteSearch.kt` (bellekte filtreleme) · `.../androidTest/.../DatabaseMigrationTest.kt` (1 700+ satır)
`flow/gradle/libs.versions.toml:24` (room 2.8.4)

**Dış kaynaklar (2026-12-12'de okundu)**
`aosp-mirror/platform_external_sqlite` @ `android-8.0.0_r1` `dist/Android.mk`, @ `android-9.0.0_r1`…`android-15.0.0_r1` `dist/Android.bp` (FTS3/FTS3_BACKWARDS/FTS4, ICU; FTS5 yok) · aynı tag'lerde `dist/sqlite3.h` `SQLITE_VERSION` · `sqlite.org/changes.html` (3.27.0, 2019-02-07: `remove_diacritics=2`) · `sqlite.org/fts3.html` (§6.2.2 harici içerik, §6.6 `prefix=`, unicode61 `remove_diacritics`) · `developer.android.com/training/data-storage/room/defining-data` (FTS bölümü; BundledSQLiteDriver cümlesi) · Google Maven: `room-fts` → 404, `room-common:2.8.5` sources (`Fts3.kt`/`Fts4.kt`/`FtsOptions.kt`; `Fts5.kt` yok), `sqlite-bundled-android:2.6.2` AAR içeriği (`.so` boyutları)

**Çalıştırılan ölçümler**
Cihaz `/system/lib64/libsqlite.so` (3.50.6) `ctypes` ile: fts5 modül hatası, fts3/4 + unicode61/icu/porter tokenizer'ları, `fts4aux` terim dökümü, Türkçe eşleşme matrisi, 50 000 satırlık gecikme/boyut/rebuild ölçümleri.
JShell (OpenJDK 21.0.13.1): `Locale.ROOT`/`tr` küçük harf, NFD+`\p{Mn}` katlama, `Collator` karşılaştırmaları.
