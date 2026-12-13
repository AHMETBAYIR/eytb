# Parite denetimi · Kalıcılık ve şemalar

Salt-okunur denetim. Bizim taraf:
`index-room/src/main/kotlin/dev/eytb/index/room/**`, `app/src/main/kotlin/dev/eytb/SqliteBudgetJournal.kt`,
`app/src/main/kotlin/dev/eytb/ParentStore.kt`; yan kanıt olarak
`AppContainer.kt`, `EytbApplication.kt`, `SqliteWatchJournal.kt`, `SqliteDenialLog.kt`,
`SqlitePlaylistStore.kt`, `FeedVisitStore.kt`.

Upstream anlık görüntüsü (bu repodaki `references/` kopyaları):

- **NewPipe** — `app/src/main/java/org/schabi/newpipe/database/**` (Room 2.7/`room3`,
  `Migrations.kt` 9 sürüm, `DatabaseMigrationTest.kt`), `subscription/*`, `stream/dao/*`,
  `feed/dao/FeedDAO.kt`.
- **LibreTube** — `app/src/main/java/com/github/libretube/db/**` (`AppDatabase.kt` v25,
  `AutoMigration` listesi, `DatabaseHolder.kt`, `DatabaseHelper.kt`, `dao/*`).
- **Flow** — bu alanda karşılığı yok: Flow yerel veritabanı taşımıyor (kalıcılık
  `DataStore`/prefs tarafında, içerik sunucudan). Bulgu üretmedi.

**Yöntem notu — upstream'de profiller yok.** Ne NewPipe ne LibreTube çok profilli bir
depo modeli taşıyor; ADR-0006'nın `profile_id` sütunu bizim tasarımımız. Bu yüzden
"profil" eksenindeki her karşılaştırma, upstream'in **çok-kipli silme/göç desenleri**
üzerinden yapıldı (tek veritabanında yabancı anahtar + cascade, transaction'a sarılmış
upsert, `MigrationTestHelper`), "onlar da böyle yapıyor" iddiası olarak değil.

---

## Bulgu özeti

| # | Bulgu | Ağırlık |
|---|---|---|
| 1 | Profil silmede `FeedVisitStore.forget` çağrılmıyor — yorum "altıncı depo"yu anlatıyor, kod atlıyor | orta |
| 2 | Silme sırası ters: ayarlar önce, veriler sonra; arada düşen süreç "sildim" der, veri kalır | orta |
| 3 | İki göçün (`onUpgrade`, `migrateIfNeeded`) hiçbir testi yok; ADR-0006'nın "46 dk kaybolmaz" iddiası kanıtsız | orta |
| 4 | `track()`/`save()` transaction dışında oku-değiştir-tüm-satırı-yaz: tombstone geri gelebilir | orta |
| 5 | `read()` iki ayrı sorgu + v1'deki döngü süzgeci düşmüş: karışık kümeleme, eski döngü dakikası affedilebilir | orta |
| 6 | Kalıcılık açılışı ana iş parçacığında: DB açılışı + göç + tam prefs yükleme | orta |
| 7 | Dört kullanıcı-verisi dosyasında WAL kapalı; Room (upstream ve kendi indeksimiz) WAL'de | küçük |
| 8 | `pinState()`: kayıt var + işaret yok → `NeedsSetup`, yani yeni PIN serbest | küçük |
| 9 | Allowlist kümenin tamamı olarak yazılıyor: eşzamanlı iki ekleme birbirini ezer | küçük |
| 10 | `LEGACY_ALLOWLIST`/`LEGACY_WINDOW_START` yeni anahtarlarla **aynı** string — "ayrı sabit" iddiası yanlış | küçük |

---

## Bulgular

### Profil silmede `FeedVisitStore.forget` çağrılmıyor · ORTA

- biz: `app/src/main/kotlin/dev/eytb/AppContainer.kt:1120-1123` — yorum aynen şunu söylüyor:
  "Altıncı depo (ticket 13): son feed ziyareti damgası. Kalırsa … o satır **hiç**
  temizlenmez." Hemen ardından gelen satır `1127: denialLog.deleteProfile(id)`; **arada
  `feedVisits.forget(id)` yok**. `app/src/main/kotlin/dev/eytb/FeedVisitStore.kt:59-62`
  metodu tanımlıyor ve KDoc'u "Profil silinince damga da gider" diyor. `forget` tek yerde
  çağrılıyor: `AppContainer.kt:1212` (feed ziyareti yazımı), profil silmede değil.
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/Migrations.kt:80`
  — `stream_state` tablosu `FOREIGN KEY(stream_id) REFERENCES streams(uid) … ON DELETE
  CASCADE`; çocuk satırlar ebeveyn silinince **şema tarafından** gider, "çağrı listesine
  eklemeyi unutma" diye bir adım yok. Aynı desen LibreTube'da
  `references/libretube/app/src/main/java/com/github/libretube/db/DatabaseHolder.kt:61-77`
  (`CONSTRAINT … ON DELETE CASCADE`).
- fark: onlarda silme ilişkisel ve tek yönlü (parent → child), bizde sekiz ayrı depoya elle
  yapılan çağrı listesi — ve liste eksik.
- öneri: `denialLog.deleteProfile(id)` satırının üstüne `feedVisits.forget(id)` ekle; kalıcı
  çözüm için silinecek depoları tek bir arayüzde (`ProfileScoped { fun forget(id) }`)
  toplayıp `deleteProfile`'ı o liste üzerinden döngüye al, böylece yeni depo eklenince
  derleyici uyarır.

### Profil silme sırası ters: önce ayarlar, sonra veri · ORTA

- biz: `app/src/main/kotlin/dev/eytb/AppContainer.kt:1109` — ilk işlem
  `store.removeProfile(id)` (ayarlar: `ParentStore.kt:149-171`, profil anahtarları silinir,
  kimlik bir daha üretilmez). Veri depoları **ondan sonra** tek tek siliniyor
  (`:1112-1136`). `store.removeProfile` ile `journal.delete`/`playlistJournal.deleteProfile`
  arasında bir istisna ya da süreç ölümü olursa profil artık hiçbir yerde görünmez ama
  `eytb_budget.db`/`eytb_watch.db`/`eytb_playlists.db` satırları durur; `ProfileId` yeniden
  kullanılmadığı için (`ParentStore.kt:113`, UUID üretimi) bu satırlar **hiçbir zaman**
  temizlenmez. İstisna yolu gerçek: `:1119 playlistJournal.deleteProfile` — sınıfın KDoc'u
  (`SqlitePlaylistStore.kt:47-48`) "okuma/yazma hataları yutulmaz, yukarı fırlatılır"
  diyor, yani bir SQLite hatası `denialLog` ve indirme silmelerini atlar.
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/playlist/dao/PlaylistDAO.kt:42`
  ve `:53` — silme işlemleri tek `@Transaction` (ya da tek cascade'lı `DELETE`) içinde;
  `references/libretube/app/src/main/java/com/github/libretube/db/dao/LocalPlaylistsDao.kt:37-38`
  `deletePlaylistItemsByPlaylistId` + `deletePlaylistById` ayrı çağrılar olsa da ikisi de
  **aynı dosyada** ve Room migration'ında cascade tanımlı (`DatabaseHolder.kt:61-77`).
- fark: onlarda silmenin yarısı kalmaz çünkü tek dosya + tek transaction (ya da cascade);
  bizde sekiz dosya arasında sıra var ve sıra "ebeveyn önce" yönünde.
- öneri: sırayı ters çevir — veri depolarını (bütçe, geçmiş, listeler, denetim, feed
  damgası, indirmeler) önce sil, `store.removeProfile(id)` **en son** çalışsın; böylece
  yarıda kalan silme yeniden denenebilir kalır ve "profil hâlâ var ama verisi yok" durumu
  (fail-closed taraf) oluşur, tersi değil.

### Göçlerin hiçbir testi yok · ORTA

- biz: `app/src/main/kotlin/dev/eytb/SqliteBudgetJournal.kt:72-86` (v1 → v2: rename +
  `INSERT … SELECT` + drop, ADR-0006 "46 dakikalık geçmiş kullanım **kaybedilmez**"
  iddiasının taşıyıcısı) ve `app/src/main/kotlin/dev/eytb/ParentStore.kt:492-529`
  (`migrateIfNeeded`: tekil anahtarlar → `default` profili). `app/src/test/kotlin/dev/eytb/`
  içinde 7 test dosyası var, hiçbiri SQLite/SharedPreferences'a dokunmuyor
  (`AppearanceTest`, `DenialCacheTest`, `DenialTextTest`, `DenyTextsTest`,
  `DownloadRowTextTest`, `PlayerSubtitleChoiceTest`, `ui/`); `app/src/androidTest` **yok**;
  Robolectric bağımlılığı yok (`grep robolectric` → 0 sonuç). Yani iki göç kodu hiç
  çalıştırılmadan sevk ediliyor.
- upstream: `references/newpipe/app/src/androidTest/java/org/schabi/newpipe/database/DatabaseMigrationTest.kt:38-46`
  (`MigrationTestHelper(databaseClass = AppDatabase::class, …)`),
  `:47` (`createDatabase(version = …)` ile eski sürümü kurar, satır yazar),
  `:80-89` (`runMigrationsAndValidate(version = …, migrations = listOf(...))` — göçü
  çalıştırır **ve** sonuç şemasını doğrular), `:116-135` (taşınan satırları tek tek
  doğrular). Repo'da 4 ayrı göç için aynı desen var (`:47`, `:140`, `:207`, …).
- fark: onlarda her göç, eski şemadan başlayıp satır içeriğini doğrulayan bir cihaz testiyle
  kanıtlanıyor; bizde göçün doğruluğu yalnız KDoc yorumunda iddia ediliyor.
- öneri: `index-room`'a `MigrationTestHelper` ekle ve `app` için aynı fikri cihaz testiyle
  kur: `context.getDatabasePath("eytb_budget.db")` üzerine v1 DDL'i + birkaç `usage` satırı
  yaz, `SQLiteOpenHelper`'ı `DB_VERSION = 2` ile aç, `read()`'in `default` profilini ve
  dakikaları döndürdüğünü doğrula. Kopyalanacak aralık:
  `DatabaseMigrationTest.kt:38-118`.

### `track()`/`save()` transaction dışında tüm satırı eziyor · ORTA

- biz: `index-room/src/main/kotlin/dev/eytb/index/room/RoomVideoSearchIndex.kt:149`
  (`val existing = dao.channel(...)`) → `:213` (`dao.updateChannel(updated)`), arada
  `:179-212` `copy(...)`; `:298-301` `save()` aynı desen (`dao.channel` → `applyTo` →
  `updateChannel`). `IndexDao.kt:150-151` `@Update` **tüm sütunları** yazar. Okuma ile yazma
  arasında transaction yok. Somut sonuç: `IndexSweeper.sweepLocked` bir kanal için
  `removeChannel` çağırırken (`RoomVideoSearchIndex.kt:112-120`: `deleteVideosOf` +
  `markRemoved`) aynı anda süren bir `track()` `existing`'i tombstone'dan **önce** okuduysa
  `removedAt = null` yazar → silinmiş kanal "izleniyor" olarak geri döner, videoları
  silinmiş olduğu için arama boş kalır ve kanal yeniden taranana kadar `pending` görünür.
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/stream/dao/StreamStateDAO.kt:41-46`
  — `@Insert(onConflict = IGNORE)` + `@Update` ikilisi **`@Transaction`** içinde
  (`fun upsert`); `references/newpipe/app/src/main/java/org/schabi/newpipe/database/feed/dao/FeedDAO.kt:161-167`
  aynı desen (`setLastUpdatedForSubscription`).
- fark: onlarda "oku → karar → yaz" tek transaction'da; bizde oku-değiştir-yaz iki ayrı
  bağlantı adımı, yani araya giren yazma sessizce kayboluyor.
- öneri: `track()` ve `save()` gövdelerini `db.runInTransaction { … }` içine al (dosyada
  desen zaten var: `:74-88`, `:114-118`, `:250`, `:267`); alternatif/ek olarak `@Query`
  UPDATE'leriyle yalnız değişen sütunları yaz — `StreamStateDAO.kt:41-46` birebir
  kopyalanabilir.

### `read()`: iki sorgu, transaction yok; v1'in döngü süzgeci kaybolmuş · ORTA

- biz: `app/src/main/kotlin/dev/eytb/SqliteBudgetJournal.kt:104-116` (çıpa sorgusu) ve
  `:125-146` (kullanım sorgusu) **ayrı ayrı**; arada bir `flush()` commit olursa eski çıpa +
  yeni satırlar eşleşir. Daha önemlisi kümeleme karışık: `:137` `cycles.putIfAbsent(...)`
  (profilin **ilk/en eski** döngüsü kazanır), `:138` `totals` **bütün döngüleri toplar**,
  `:140` `channels` her kanal için **son okunan** satırı tutar, `:143` `carry` de öyle.
  v1'de aynı fonksiyon çıpanın döngüsüne göre süzüyordu (`git show 41eafaa:app/src/main/kotlin/dev/eytb/SqliteBudgetJournal.kt`
  satır 96-110: `WHERE cycle_start_ms = ?`), yani "tek döngü" varsayımı okuma tarafında da
  korunuyordu; v2 varsayımı yalnız `write()`'ın budamasına bırakıyor (`:179-183`).
  İki döngü satırı bir şekilde diskte kalırsa: `BudgetPersister.restore`
  (`playback/src/main/kotlin/dev/eytb/playback/BudgetJournal.kt:143`) dakikaları **eski**
  döngü anahtarına yazar, motor ise `PolicyEngine.kt:236` ile **bugünkü** anahtarı okur →
  o dakikalar affedilir (fail-open), kırpıntı ise iki döngüden toplanıp çifte sayılır.
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/feed/dao/FeedDAO.kt:161-167`
  ve `references/libretube/app/src/main/java/com/github/libretube/db/dao/LocalPlaylistsDao.kt:15-17`
  — çok parçalı durumu tek okumada veren her DAO metodu `@Transaction` ile işaretli, yani
  okuma sırasında başka bir yazma araya giremiyor.
- fark: onlarda çok tablolu/çok sorgulu okuma tek transaction; bizde çıpa ile dakikalar iki
  ayrı anın fotoğrafı olabiliyor ve satır süzgeci yerini "tek döngü var varsayımı"na bırakmış.
- öneri: iki sorguyu `db.beginTransaction()`/`setTransactionSuccessful()` içine al ve
  `ORDER BY` yerine çıpanın döngüsünü esas al (`WHERE cycle_start_ms = (SELECT cycle_start_ms
  FROM clock WHERE id = 1)` — v1'deki süzgecin aynısı); kopyalanacak aralık:
  kendi v1'imiz, `git show 41eafaa:…:96-110`.

### Kalıcılık açılışı ana iş parçacığında · ORTA

- biz: `app/src/main/kotlin/dev/eytb/EytbApplication.kt:38` — `container = AppContainer(this)`
  `Application.onCreate` içinde, yani ana thread'de. `AppContainer.kt:114` `ParentStore(context)`
  → `init { migrateIfNeeded() }` (`ParentStore.kt:68-70`, `:492-529`) senkron `commit()`;
  `:131` `SqliteBudgetJournal(context)` + `:168` `journal.read()` → `getReadableDatabase()`
  ilk açılışta `onUpgrade`'i (rename + `INSERT … SELECT` + drop) ana thread'de koşturur;
  `:158` `SqliteDenialLog(context)` → `init { load() }` (`SqliteDenialLog.kt:61-66`) tüm
  denetim tablosunu ana thread'de okuyor. `SqlitePlaylistStore`/`SqliteWatchJournal`
  açılışta açılmıyor (lazy) — yani ayrım tutarsız: iki depo ana thread'de, ikisi değil.
- upstream: `references/libretube/app/src/main/java/com/github/libretube/db/DatabaseHelper.kt:29-34`
  — DB'ye dokunan çağrı `withContext(Dispatchers.IO)` içinde; Room builder'ları
  (`DatabaseHolder.kt:92-103`, NewPipe `AppDatabase`) `allowMainThreadQueries()` çağırmıyor,
  yani ana thread'de sorgu **çalışma zamanı hatası** olur. Tek istisna test altyapısı:
  `references/newpipe/app/src/androidTest/java/org/schabi/newpipe/testUtil/TestDatabase.kt:16`.
- fark: upstream'de ana thread'de DB açmak yapısal olarak imkânsız (Room engelliyor); bizde
  açılışta göç dahil her şey UI thread'inde ve bunu engelleyen bir şey yok.
- öneri: `AppContainer`'ın disk işlerini (prefs göçü, `journal.read()`, `denialLog.load()`)
  tek bir `Dispatchers.IO` başlangıç işine taşı ve `AppContainer`'ı o iş bittiğinde
  yayınla; kısa vadede `journal.read()` çağrısını ilk kareden sonraya ertelemek de
  göçün UI thread'ini bırakır.

### Dört kullanıcı-verisi dosyasında WAL kapalı · KÜÇÜK

- biz: `app/src/main/kotlin/dev/eytb/SqliteBudgetJournal.kt:56-57`,
  `SqliteWatchJournal.kt:49-50`, `SqlitePlaylistStore.kt:50-52`, `SqliteDenialLog.kt:51-52`
  — hepsi `SQLiteOpenHelper` ve hiçbirinde `setWriteAheadLoggingEnabled(true)` ya da
  `onConfigure`'da `enableWriteAheadLogging()` yok (`grep -rn "enableWriteAheadLogging\|
  setWriteAheadLoggingEnabled\|JournalMode" app index-room` → 0 sonuç). Sonuç: dört dosya da
  platformun varsayılan günlük kipinde (AOSP `SQLiteGlobal.getDefaultJournalMode()`:
  PERSIST, düşük RAM'li cihazda TRUNCATE) ve tek bağlantı üzerinden serileşiyor.
  `SqliteDenialLog.kt:57-60` bunu elle telafi ediyor ("SQLite'a oradan yazmak ana iş
  parçacığını bloklayabilir" gerekçesiyle tek yazıcı iş parçacığı) — yani eksik WAL'in
  bedeli kodda zaten ödenmiş durumda.
- upstream: `references/libretube/app/src/main/java/com/github/libretube/db/DatabaseHolder.kt:92-103`
  ve bizim `index-room/src/main/kotlin/dev/eytb/index/room/EytbIndexDatabase.kt:44-49` Room
  `Room.databaseBuilder(...)`; `setJournalMode` çağrılmıyor → `JournalMode.AUTOMATIC`, ve
  Room 2.7'nin bayt kodu (`RoomDatabase$JournalMode.resolve$room_runtime`, `javap` ile
  doğrulandı) bunu `ActivityManager.isLowRamDevice == false` iken
  **`WRITE_AHEAD_LOGGING`**'e çözüyor. Yani aynı cihazda upstream DB'leri (ve bizim
  indeksimiz) WAL'de, bütçe/geçmiş/liste/denetim dosyaları değil.
- fark: aynı uygulamada iki farklı günlük kipi; kullanıcı verisi taşıyan dosyalar
  okuyucu-yazıcı çekişmesinde bloklanabilen tarafta.
- öneri: dört helper'ın `onConfigure`'una `db.enableWriteAheadLogging()` ekle (API 26+;
  `SqlitePlaylistStore.kt:57-62` zaten `onConfigure` override ediyor, aynı yere iki satır).

### `pinState()`: kayıt var, işaret yok → yeni PIN serbest · KÜÇÜK

- biz: `app/src/main/kotlin/dev/eytb/ParentStore.kt:173-186` — `setupDone == false` ise
  `pin_record` okunabilir ve `PinRecord.parse` başarılı olsa bile `NeedsSetup` dönüyor;
  `savePin` (`:188-193`) kaydın üzerine yazıyor. Sınıfın KDoc'u (`:49-53`) tersini
  vaat ediyor: "İşaret var ama kayıt yok ya da **çözümlenemiyorsa** … uygulama kilitli kalır;
  'kurulum yapılmamış' varsayımına **düşülmez** — o düşüş, kaydı bozan herkese yeni PIN
  belirleme hakkı verirdi." ADR-0004 (Consequences) de "kayıt okunamazsa uygulama kilitli
  kalır" diyor. Bugün bu duruma düşen bir kod yolu yok: iki anahtar aynı `commit()`'te
  yazılıyor (`:188-193`) ve başka yazan yok (`grep KEY_PIN_RECORD` → yalnız 175/190).
  Yani latent bir fail-open menteşesi, aktif bir açık değil.
- upstream: yok — ne NewPipe ne LibreTube PIN taşıyor (`grep -rn "pinHash\|pinEnabled\|
  PinLockscreen" references/newpipe/app/src/main references/libretube/app/src/main` → 0
  sonuç). Karşılaştırma bu yüzden kendi sözleşmemizle: `docs/adr/0004-pin-security.md`
  (Consequences, madde "Kayıt okunamazsa uygulama **kilitli kalır**").
- fark: kayıt okunabiliyorken kilit açan taraf (NeedsSetup) seçiliyor; kural kilitli tarafı
  seçmesini söylüyor.
- öneri: `setupDone == false && serialized != null && PinRecord.parse(serialized) != null`
  ise `PinState.Ready(record)` dön (yalnız gerçekten yoksa `NeedsSetup`); böylece işaretin
  kaybı yeni PIN hakkı vermez.

### Allowlist kümenin tamamı olarak yazılıyor · KÜÇÜK

- biz: `app/src/main/kotlin/dev/eytb/ParentStore.kt:218-237` — `getStringSet` → `current +
  id.value` → tek `putStringSet`. `removeChannel` (`:238-248`) aynı desen. İki ekleme
  birbirinin arasına girerse son yazan kazanır ve diğer kanal sessizce kaybolur. Aynı
  dosyada, aynı soru (bu kanal listede mi?) **iki ayrı biçimde** saklanıyor: üyelik tek bir
  blob'ta, kanal adı ve tavan ise kanal başına anahtarda (`ch_<kanal>`, `cap_<kanal>`,
  `:200-212`, `:257-274`).
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/subscription/SubscriptionEntity.kt:19-30`
  — doğal anahtar (`service_id`, `url`) üzerinde `unique` indeks;
  `references/newpipe/app/src/main/java/org/schabi/newpipe/database/subscription/SubscriptionDAO.kt:92-99`
  `@Insert(onConflict = IGNORE)` + `@Transaction fun upsertAll`. Ekleme **satır** işlemi,
  diğer eklemeyi ezmiyor.
- fark: onlarda "abone ekle" tek satırlık atomik işlem; bizde tüm listenin yeniden yazımı.
- öneri: üyeliği de kanal başına anahtara çevir (`prof_<id>_ch_<kanal> = ad`, tavan anahtarı
  zaten öyle) ve `allowlistIds`'i `prefs.all` öneği taramasıyla üret — `addChannel` yalnız
  kendi anahtarını yazsın, o zaman yarış kaybolur.

### `LEGACY_*` sabitleri yeni anahtarlarla aynı string · KÜÇÜK

- biz: `app/src/main/kotlin/dev/eytb/ParentStore.kt:612-619` — yorum "Adları bilinçli olarak
  yeni anahtarlardan farklı: göç kodu bir gün yanlışlıkla canlı okuma yaparsa derleyici
  değil, test yakalasın diye ayrı sabitler" diyor; ama `:615 LEGACY_ALLOWLIST = "allowlist"`
  ile `:578 KEY_ALLOWLIST = "allowlist"` **aynı**, `:618 LEGACY_WINDOW_START =
  "window_start"` ile `:580 KEY_WINDOW_START = "window_start"` **aynı**. Bugün zararsız
  (canlı anahtarlar `prof_<id>_…` biçiminde, `:533`), yani kural ihlali işlevsel bir
  hataya dönüşmüyor — ama yorumun iddia ettiği koruma yok.
- upstream: `references/newpipe/app/src/main/java/org/schabi/newpipe/database/Migrations.kt:43-46`
  — "bu sorgular hardcoded olmak **zorunda**, çünkü şema ve isimler sonradan değişebilir ve
  o zaman eski göç betikleri geçersiz olur". Onlar eski adı göç dosyasında donduruyor,
  yenisiyle karışması mümkün değil.
- fark: onlarda eski ad göç dosyasında sabit ve yalnız orada; bizde eski ve yeni sabit aynı
  metne işaret ediyor, ayrım yalnız yorumda.
- öneri: ya yorumu düzelt (aynı adlar kabul edildiğini yaz) ya da göç okumasını tek bir
  yerde, literal string'lerle ve `LEGACY_` öneki olmadan yap — `Migrations.kt:43-46`'daki
  gerekçe birebir geçerli.

---

## Meşru sapmalar (bulgu değil)

- **İndeks veritabanı destructive migration ile siliniyor.**
  `index-room/.../EytbIndexDatabase.kt:30,44-49` (`version = 2`,
  `fallbackToDestructiveMigration(dropAllTables = true)`) — LibreTube'un 25 sürümlük
  migration yükünün (`references/libretube/app/src/main/java/com/github/libretube/db/AppDatabase.kt:53-65`)
  tersi. Gerekçe kodda yazılı ve doğru: indeks türetilebilir bir önbellek, izin kaynağı
  `:policy`. Üstelik kurtarma yolu var: `IndexSweeper.sweepLocked`
  (`app/src/main/kotlin/dev/eytb/IndexSweeper.kt:149-171`) her geçişte allowlist'teki her
  kanal için `index.track(...)` çağırıyor, yani silinen `channel` satırları bir sonraki
  açılışta yeniden doğuyor. **Doğrulandı, eksik davranış değil.**
- **`PRAGMA foreign_keys=ON` yalnız `SqlitePlaylistStore`'da açık.**
  `SqlitePlaylistStore.kt:54-59` — diğer üç helper'da yabancı anahtar yok, dolayısıyla
  açılması gereken bir şey de yok. Tutarlılık değil, sadece gerektiği yerde var.
- **`DELETE`/budama stratejisi `SqliteDenialLog`'ta (§KEPT_PER_PROFILE = 100).**
  `SqliteDenialLog.kt:174-180` — LibreTube'un arama geçmişini 20'de tutan deseniyle
  (`references/libretube/.../DatabaseHelper.kt:15-22`) aynı fikir; upstream'e denk, sapma
  değil.
- **Room'un `@Update` ile tüm satırı yazması tek başına sapma değil** — sorun olan,
  okuma ile yazmanın aynı transaction'da olmaması (bkz. bulgu 4).
- **Bütçe defterinin göçü "rename + kopyala, asla drop".** `SqliteBudgetJournal.kt:72-86`
  — ADR-0006 "sessiz veri kaybı yasak" ile uyumlu; LibreTube'un `ALTER TABLE … ADD COLUMN`
  desenleriyle (`DatabaseHolder.kt:13-17`) aynı ruh. Sorun göçün kendisinde değil, testinin
  olmamasında (bulgu 3).

## Kopyalanabilir kod

| Ne | Kaynak | Neden |
|---|---|---|
| Göç testi iskeleti | `references/newpipe/app/src/androidTest/java/org/schabi/newpipe/database/DatabaseMigrationTest.kt:38-118` | `MigrationTestHelper` + eski sürümü satırla doldurup göçü çalıştırıp **satır içeriğini** doğruluyor; bulgu 3'ün doğrudan çözümü. |
| Transaction'lı upsert | `references/newpipe/.../database/stream/dao/StreamStateDAO.kt:41-46` | insert-ignore + update ikilisini `@Transaction`'a alan 6 satır; bulgu 4'ün deseni. |
| Çok sorgulu okuma | `references/newpipe/.../database/feed/dao/FeedDAO.kt:161-167`, `references/libretube/.../db/dao/LocalPlaylistsDao.kt:15-17` | "oku → karar → yaz" ve "birden fazla tablo oku" tek transaction; bulgu 5. |
| Göçte dondurulmuş eski adlar | `references/newpipe/app/src/main/java/org/schabi/newpipe/database/Migrations.kt:43-62` | Eski DDL/isim göç dosyasında literal; bulgu 10. |
| Doğal anahtar + unique indeks | `references/newpipe/.../database/subscription/SubscriptionEntity.kt:19-30` + `SubscriptionDAO.kt:92-99` | "Listeye ekle" işlemini satır düzeyine indiren desen; bulgu 9. |

## Kapsam dışı bıraktıklarım / doğrulayamadıklarım

- **AOSP varsayılan günlük kipi** (`PERSIST` / düşük RAM'de `TRUNCATE`) repodan değil,
  platform bilgisinden; cihazda `PRAGMA journal_mode` ile **ölçülmedi** (salt-okunur denetim,
  adb yasak). Room tarafı ise bayt koduyla doğrulandı (gradle önbelleğindeki
  `room-runtime` üzerinde `javap`).
- `SqliteBudgetJournal.read()`'in ürettiği çok-döngülü durum **kod yoluyla üretilemiyor**:
  `write()` her yazmada diğer döngüleri siliyor (`:179-183`). Bulgu 5 bu yüzden "bugün
  ulaşılamaz, sözleşme düzeyinde" olarak yazıldı; tetikleyicisi ancak dışarıdan müdahale ya
  da gelecekteki bir yazma yolu olabilir.
- `download/` ve `lists/` modüllerinin kendi şemaları (`SqlitePlaylistStore` dışında)
  incelenmedi; alan tanımı gereği yalnız `index-room`, `SqliteBudgetJournal` ve
  `ParentStore` eksenindeydim, diğer dosyalar yalnız silme zinciri için okundu.
- Eşzamanlılık iddiaları **kod okumasıyla** kuruldu; hiçbir yarış cihazda yeniden
  üretilmedi (adb/screencap yasak). Hangi iş parçacığının hangi metodu çağırdığı
  `IndexSweeper.request/sweep` (kendi thread'i), `BudgetPersister.flush` (zamanlayıcı) ve
  Compose `LaunchedEffect` + `withContext(Dispatchers.IO)` (`SearchScreen.kt:102-117`,
  `IndexSweepSection.kt:56-60`) üzerinden izlendi.
- Flow'un bu alanda karşılığı yok; `downloads.md`/`search.md`'deki gibi Flow eksenli bir
  karşılaştırma burada mümkün değildi.
