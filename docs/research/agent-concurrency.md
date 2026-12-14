# Ajan eşzamanlılığı: ölçülen maliyet ve öneri

Bu belge **ölçülmüş** verilerle şu soruya cevap verir: aynı checkout'ta 2–3 ajan paralel
çalışırken, orkestratör tek başına commit atarken hangi izolasyon kombinasyonu doğru?
Uygulama kodu değişmedi; commit atılmadı. Her sayı yanında onu üreten komut/kanıt var.

## 0. Özet (tek paragraf)

Ölçülen hasar küçük ama **yapısal**: eşzamanlılık yüzünden en az **2 commit iki ticket'ı
birleştirmek zorunda kaldı** (`6e24099`, `21f550b` — ikisinin de gövdesinde gerekçe yazılı),
**1 derleme başka bir ajanın WIP'i yüzünden kırmızıydı** (`Variable 'MIGRATION_2_3' must be
initialized`, ajan `bc21be9a`), **1 commit yarım dosyayı süpürdü** (`49c5c88`, kural bu yüzden
`2613c6f`'de AGENTS.md'ye girdi). Hub dosya `AppContainer.kt` (1873 satır, 19 bölüm)
commit'lerin **%21,6'sında** var ve **hiçbir zaman tek başına** dokunulmadı. Öneri:
**yazma kümesi beyanı (zorunlu) + hub dosyalar için worktree izolasyonu + kilit kaydı +
pre-commit kapısı**; pre-commit kapısı ölçüldü: sıcak daemonda **1–11 s**, sahada p90 14,7 s.
Bunun kapatmadığı hata: **yazma kümeleri ayrık olsa da arayüz kayması** (bir ajan API'yi
değiştirir, öteki çağrı yerini) — onu yalnız orkestratörün entegre ağaçta koştuğu kapı yakalar.

## A. Ölçülen maliyet

### A.1 Commit geçmişi

| Ölçüm | Değer | Kanıt |
|---|---|---|
| Toplam commit | **134** | `git rev-list --count HEAD` |
| Eşzamanlılık yüzünden birleşen commit | **2** | `6e24099`, `21f550b` — gövdede gerekçe |
| Bu iki commit'in dosya sayısı | **37** ve **26** | `git show --name-only` |
| Başlığında `+` olan (birden çok iş) commit | 30 | `git log --format=%s \| grep -c '+'` |
| `AppContainer.kt` dokunulan commit | **29 / 134 = %21,6** | `git log --oneline -- AppContainer.kt \| wc -l` |
| `AppContainer.kt` içeren commit'lerde dosya dokunuşu | **780** (commit başına **26,9**) | `git show --name-only` toplamı |
| Yalnız `AppContainer.kt`'a dokunan commit | **0** | aynı döngüde `files<=1` sayısı |
| Bu 29 commit'ten ticket/parity işi olan | 24 | `git log -1 --format=%s` grep |

İki birleşik commit'in gövdesi, sebebi **açıkça eşzamanlılığa** bağlıyor — bu, varsayım değil
alıntı:

- `6e24099` (ticket 33 + parity #6/#7, 37 dosya): *"NEDEN TEK: iki calisma da AppContainer.kt'ye
  dokundu (searchWithLimit + downloadOptions). Ayri commit'lersem arada DERLENMEYEN agac
  kalirdi; tek commit'te agac yesil."*
- `21f550b` (parity #15 + #19, 26 dosya): *"IKI CALISMA DA AYNI AGACTA: PlaybackRuntime/
  PlaybackService'e ikisi de dokundu; ayri commit'lersem arada derlenmeyen agac kalirdi."*

Geri kalan 28 "+"'lı commit seri tek ajan işi olabilir; **sayıya katmadım** (kanıt yok).

`49c5c88` vakası (yarım oynatıcı dosyası yanlış commit'e süpürüldü) commit mesajında iz
bırakmaz; izi **kuralın kendisinde**: `git log -S 'git add <dosyalar>' -- AGENTS.md` →
`2613c6f` (2026-12-13). Yani kural, olaydan *sonra* yazıldı ve o tarihten bu yana AGENTS.md
§Commit disiplini'de duruyor (`AGENTS.md:100`). Kural **yazılı**; uyulduğunun kanıtı, `49c5c88`
sonrası 35 commit'te oynatıcı dosyasına dokunan commit'lerin hepsinin başka dosyalarla
birlikte, tek ticket numaralı olması (`git log 49c5c88..HEAD -- EytbPlayerScreen.kt` → 4 commit,
hepsi tek konu). Bu bir *yokluk kanıtı*, güçlü değil; kural yine de tekrar denetlenmeli (ticket 66).

### A.2 Derleme kırılmaları (ajan transcript'leri)

Kaynak: `/data/data/com.termux/files/home/.tmp/pi-subagents-10477/**/tasks/*.output` (JSONL).
eytb oturumunda **74** ajan transcript'i var (repo genelinde 150 `.output`).

| Ölçüm | Değer | Yöntem |
|---|---|---|
| Kotlin derleme hatası (`e: file:///…`) üreten ajan | **35 / 74 = %47** | `grep -o 'e: file:///'` |
| Toplam derleme hatası satırı | **452** | aynı |
| `BUILD FAILED` satırı | **128** | `grep -o 'BUILD FAILED'` |
| Hatası olan ajan başına hata | **12,9** | 452 / 35 |
| Ölçülen gradle koşusu (süreli) | **529** | `message.durationMs` |
| Gradle süresi medyan / p90 / max | **2,7 s / 14,7 s / 180,2 s** | aynı |
| 74 ajanın toplam gradle duvar saati | **1,13 saat** | 529 sürenin toplamı |

**Dürüst ayrım:** 452 hatanın **hangisi** eşzamanlılıktan, hangisi ajanın kendi yazım hatasından
geldiği transcript'ten tek tek atfedilemez. Eşzamanlılığa **kanıtla** bağlanan vaka bir tane:

- `IndexMigrations.kt` `MIGRATION_2_3` hatası — hatayı gören ajan `bc21be9a` (4 hata satırı),
  dosyanın sahibi ajan `c5b021e3`; orkestratörün gönderdiği düzeltme mesajı transcript'te:
  *"Derleme şu an kırmızı, senin dosyan yüzünden … Ayrıca paralel iki ajan daha çalışıyor;
  AppContainer.kt, ParentStore.kt, … dosyalarına dokunma."* (`c5b021e3`, 2 hata satırı).
  Maliyet: 1 kırmızı ölçüm + 1 yönlendirme turu + 1 sahibin düzeltme turu.

Yani: **kırılmaların çoğu kendi hatamız, ama paylaşılan ağaç kırılmayı "kimin" olduğunu
belirsizleştiriyor ve ölçüm yapan ajanı yanlış yere bakmaya zorluyor.** Bu, maliyetin asıl
kaynağı: teşhis turu.

### A.3 Tur bütçesi

Transcript'lerde sahiplik uyarısı (`dokunma`) **511 kez** geçiyor; `paralel` kelimesi 23
transcript'te. Her dispatch aynı dosya listesini yeniden yazıyor: bu **saf token maliyeti** ve
her seferinde yeniden karar. Ölçülebilir tur kaybı şu iki yönlendirme mesajı
(`c5b021e3`, `34f9959e` — "Derleme şu an kırmızı… ağacı YEŞİL bırak"): **2 tur** doğrudan
eşzamanlılık kaynaklı. Bir ajanın tipik bütçesi ~24 tur (`5088473` başlığı: "24 tur, 2 derleme"),
yani kayıp tur başına **~%4**; asıl kayıp, kırmızı ağaçta geçen *duvar saati*.

## B. Strateji karşılaştırması — bu repo için

Kısıt: **orkestratör commit atar**, 2–3 ajan aynı anda, tek cihaz (Termux, `$TMPDIR` yazılabilir,
`/tmp` değil), Gradle daemon tek, APK tek.

| Strateji | Bu repoda ne demek | Ölçülen/somut maliyet | Neyi çözer |
|---|---|---|---|
| **Ayrık dosya kümesi** (bugün) | orkestratör her dispatch'te sahiplik verir | 511 "dokunma" satırı; `AppContainer.kt` paylaşıldığında **çöker** (`6e24099`, `21f550b`) | Birbirine değmeyen işlerde sıfır maliyet |
| **Worktree / ajan** (`isolation: "worktree"`) | her ajan kendi checkout'u, dalda saklı | Kurulum: dal+checkout; disk: her ağaçta `build/` (~yüzlerce MB) ve **ayrı Gradle önbelleği** → ilk derleme 180 s'ye kadar (ölçülen max) | Aynı dosyaya eşzamanlı yazmayı **tamamen** keser; `49c5c88` ve `MIGRATION_2_3` sınıfını bitirir |
| **Dal / ajan, aynı checkout** | ajanlar `git switch -c` | Index, HEAD, çalışma ağacı **paylaşımlı** → bir ajanın switch'i ötekini bozar | Hiçbir şey; bu repoda **reddedilmeli** |
| **Yama tabanlı** | ajan `.patch` üretir, orkestratör seri uygular | Ekstra gidiş-dönüş; bu repoda commit başına **26,9 dosya**, yamalar çakışınca bağlam kaybı | Yazmayı tamamen serileştirir; en güvenli, en yavaş |
| **Dosya kilidi** (`tools/locks.sh`) | yazmadan önce `acquire`, sonra `release` | ~0 maliyet; **zorlayıcı değil**, bayat kilit riski (TTL ile) | Hub dosyada "önce kim" sorusunu cevaplar, çakışmayı **görünür** yapar |
| **Bölüm sahipliği** (hub'ı fiziksel böl) | `AppContainer.kt` → 6–7 holder sınıfı | Tek seferlik refactor (~800/1873 satır taşınır) | Hub'ı ortadan kaldırır; asıl kök neden (bkz. §C) |
| **Yazmaları serileştir** | okuma paralel, yazma orkestratörden sırayla | Tur başına 1 gidiş-dönüş; 3 ajanla ~3× yavaş | En güvenli; tüm çakışma sınıfları |

### Öneri (bu repo, bu kısıt)

1. **Yazma kümesi beyanı zorunlu.** Her ajan brief'inde `docs/agents/ownership.md` şablonu:
   *yazacağım dosyalar* / *salt-okunur* / *kilit alacağım hub dosyalar*. Beyan edilmeyen dosyaya
   yazmak ihlal.
2. **Hub dosya görürse worktree.** Yazma kümesi `AppContainer.kt` (ya da başka hub) içeriyorsa
   ajan **`isolation: "worktree"`** ile koşar. Bu repo bunu zaten 4 kez yaptı (`.tmp/pi-agent-*`
   kökleri: `6f796cde`, `a2ae5d50`, `7c9b52e4`, `1d855a72`) — yani mekanizma çalışıyor.
3. **Ayrık küme görürse aynı ağaç + kilit.** Küçük işlerde sıcak Gradle önbelleği korunur
   (ölçülen: yazma yoksa kapı 1 s). Hub'a dokunacaksa `tools/locks.sh acquire` ile sıraya girer;
   kilit doluysa **worktree'ye geçer**, beklemez.
4. **Pre-commit kapısı** (`.git/hooks/pre-commit`, §D) — orkestratörün commit'i kırmızı ağaçtan
   geçemez.
5. **Entegre ağaçta son kapı.** Worktree'den birleştirilen her dal için orkestratör bir kez
   `:app:assembleDebug` koşar (ölçülen: 11 s sıcak, 180 s soğuk).

**Kapatmadığı hata modu:** **arayüz kayması**. İki ajan *ayrık* dosyalara yazar (A:
`PlaybackRuntime` imzasını değiştirir, B: `PlaybackService` çağrı yerini eski imzayla bırakır);
kilitler görmez (kilit yok), worktree görmez (her ağaç kendi içinde derlenir), birleştirme
metinsel olarak temiz geçer, ağaç **semantik olarak kırmızı** olur. Tek savunma: entegre ağaçta
orkestratörün koştuğu kapı ve "yeşil olmadan commit yok" kuralı. İkinci kapatılmayan alan:
**aynı dosyanın iki bölümü** — kilit dosya granülerliğinde çalışır; iki ajan dosyanın farklı
bölümlerini düzenlese de kilit birini bekletir (bu bilinçli: yavaş ama doğru).

## C. Hub dosya: `AppContainer.kt`

Ölçüm (`app/src/main/kotlin/dev/eytb/AppContainer.kt`):

| Ölçüm | Değer |
|---|---|
| Satır | **1873** |
| Bölüm başlığı (`// ----`) | **19** |
| Dokunulan commit | **29** (%21,6) |
| Yalnız bu dosyaya dokunan commit | **0** |
| Bu commit'lerdeki toplam dosya dokunuşu | **780** (26,9/commit) |
| Ekleme / silme | **+2070 / −193** (dosya neredeyse hep *büyüyor*) |
| Son 30 commit'te dokunulma | **9 / 30** |

Bölüm bölüm büyüklük (satır aralıkları dosyadaki başlıklardan):

| Bölüm | Satır aralığı | ~satır |
|---|---|---|
| kurulum + feed çekirdeği | 128–551 | 424 |
| listeler (21) | 1072–1264 | 193 |
| indirme | 552–692 | 141 |
| yerel arama indeksi (06·26) | 808–940 | 133 |
| profiller | 1384–1508 | 125 |
| görünüm (17) | 1769–1873 | 105 |
| veri sıfırlama (45) | 719–807 | 89 |
| feed sıralaması (35) | 1546–1627 | 82 |
| feed tazeliği | 1628–1704 | 77 |
| kanaldan kaydedilen listeler (36) | 1265–1339 | 75 |
| denetim kaydı (18) | 941–1014 | 74 |
| geçmiş | 1015–1071 | 57 |
| motor | 1340–1383 | 44 |
| kurulum | 1509–1539 | 31 |
| bütçe ve pencere | 1729–1758 | 30 |
| yaşam döngüsü | 693–718 | 26 |
| kanal sınırları (24) | 1705–1728 | 24 |
| görünüm (17) | 1759–1768 | 10 |
| kanal allowlist | 1540–1545 | 6 |

**Bölmeye değer mi? Evet — ama tek, seri bir ticket olarak.** Gerekçe sayıyla:

- 29 commit'in 24'ü ticket/parity işi → hub **her ticket'ın yolunda**. Paylaşılan dosya
  yüzünden 2 commit birleştirildi (`6e24099`: arama + indirme; ikisi de burada).
- 19 bölümün **~800 satırı** birbirinden bağımsız görünüyor (indirme, indeks, listeler,
  profiller, geçmiş, denetim, feed). Bölünürse `6e24099`/`21f550b` gibi birleştirmeler
  **gereksiz** hale gelir: arama `SearchHolder`'a, indirme `DownloadsHolder`'a yazar.
- Ortak durum az ama **gerçek**: `libraries`, `localGates`, `denialLog`, `indexDbDelegate`,
  `playlistFilters` birden çok bölümden okunuyor (satır 196, 327, 409, 412, 810) → holder'lar
  `AppContainer`'ı constructor argümanı olarak almalı, kendi bağlantılarını kurmamalı.
- **Bölmeyi tek ajan yapmalı.** Aksi halde bölme işi, bölmeye çalıştığı çakışmanın kendisi olur
  (5 ajan 5 bölüm = 5 kez 1873 satırlık dosya). Ticket 64 bunun için "tek ajan, seri, davranış
  değişikliği yok" diyor.

Kazanç tahmini: zorunlu birleşik commit sayısı 2 → 0 (hub yoksa aynı dosya yok) ve
`dokunma` uyarı listesinin en uzun maddesi ortadan kalkar.

## D. Uygulanabilir zorlama

### D.1 `tools/locks.sh` (yazıldı, kendi üzerinde test edildi)

`flock` (util-linux) + `.git/eytb-locks/` altında **lease** dosyası. `flock` süreçle ölür, o
yüzden kilit *sahip + TTL* olarak yazılır; `flock` yalnız okuma-yazma yarışını kapatır.

```
tools/locks.sh acquire app/src/main/kotlin/dev/eytb/AppContainer.kt --owner agent-a --purpose "ticket 61"
tools/locks.sh list
tools/locks.sh release app/src/main/kotlin/dev/eytb/AppContainer.kt --owner agent-a
```

- `acquire` dolu ve **bayat değilse** çıkış **2** + sahibi/yaşını basar → ajan beklemek yerine
  worktree'ye geçer.
- TTL varsayılan **3 saat** (`--ttl`), bayat kilit devralınır ve `BAYAT kilit devralındı` uyarısı
  stderr'e yazılır.
- `release` yabancı sahiple **reddeder** (çıkış 2), `--force` ile zorlanır.
- Yol doğrulama: mutlak yol, `..`, `[A-Za-z0-9._/-]` dışı karakter **reddedilir**.
- Kilitler `.git/` içinde: çalışma ağacını kirletmez, commit'e girmez.

Test (bu repoda, `tools/locks.sh` üzerinde): acquire → 2. acquire **başarısız (2)** → `release`
yanlış sahiple **reddedildi** → doğru sahiple bırakıldı → yeniden acquire **başarılı**; `--ttl 1`
+ 2 s bekleyince devralma **BAYAT** uyarısıyla başarılı. Ayrıntı: komut çıktısı commit mesajında
değil, bu belgenin yazıldığı PR'da `tools/locks.sh` test çıktısı olarak raporlandı.

**Sınırı:** kilit **zorlayıcı değil**. Bir ajan `acquire` çağırmadan yazarsa kimse durdurmaz.
Bu yüzden kilit, worktree kararının *girdisi* olarak kullanılmalı ("kilit doluysa worktree"),
tek başına izolasyon sayılmamalı.

### D.2 Pre-commit kapısı — ölçüldü

`.git/hooks/pre-commit` → hızlı alt küme:

```bash
#!/usr/bin/env bash
set -e
export ANDROID_HOME=${ANDROID_HOME:-/data/data/com.termux/files/usr/opt/android-sdk}
./gradlew --offline :policy:test :gate:test :app:assembleDebug --console=plain >/dev/null
```

Bu cihazda ölçülen süreler (Gradle daemon sıcak, `--offline`, çevrimdışı bağımlılık önbelleği):

| Koşu | Süre |
|---|---|
| `:policy:test :gate:test :app:assembleDebug` (değişiklik yok, 115 görev) | **1 s** |
| `:policy:test :gate:test --rerun-tasks` (9 görev) | **2 s** |
| `:app:compileDebugKotlin --rerun-tasks` (tüm bağımlılıklar) | **9 s** |
| `:app:assembleDebug --rerun-tasks` (110 görev) | **11 s** |
| Sahada 529 gerçek gradle koşusu (ajan transcript'leri) | medyan **2,7 s** · p90 **14,7 s** · max **180,2 s** (soğuk) |

Yani kapı **pratikte 3–15 s**, en kötü soğuk durumda ~3 dk. 3 ajan × günde onlarca commit için
kabul edilebilir. Not: `--rerun-tasks` ile ölçülen 11 s, **Gradle build cache**'ten gelen bir üst
sınırdır; gerçek düzenleme sonrası maliyet transcript'lerdeki p90 (14,7 s) mertebesinde.

**Uyarı:** kapı yalnız *derlenir + hızlı testler geçer* der. `:app` UI'ı ve cihaz davranışı
kapsam dışı — bu yüzden `docs/research/agent-ui-testing.md`'deki kural (tap değil köprü) hâlâ
geçerli.

### D.3 Yazma kümesi beyanı

`docs/agents/ownership.md` şablonu (ticket 65). Her brief'e kopyalanan 5 satır: yazacağım
dosyalar, salt-okunur dosyalar, kilit alacağım hub dosyalar, izolasyon türü (aynı ağaç/worktree),
ve "beyan dışına yazarsam iş geçersiz" cümlesi. Bugünkü 511 `dokunma` satırının yerini **tek
şablon + dosya listesi** alır.

### D.4 Orkestratör kuralları (AGENTS.md'de var, doğrula)

- `git add -A` ajan çalışırken **yasak** — `AGENTS.md:100`, kural `2613c6f`'de girdi (2026-12-13),
  `49c5c88` vakasından sonra. **Doğrulandı: yazılı.** Uyum: 49c5c88 sonrası 35 commit'te oynatıcı
  dosyasına dokunan 4 commit'in hepsi tek konulu (`git log 49c5c88..HEAD -- EytbPlayerScreen.kt`).
- Commit öncesi `git status --short` okunur ve **beyan edilen yazma kümesiyle** karşılaştırılır
  (AGENTS.md'de "beklenen dosya sayısı doğrulanır" var; eksik olan **beyanla** karşılaştırma).
- Commit mesajı **ölçüleni** yazar (zaten kural).

## E. Ticket'lar

| Ticket | Tür | İçerik |
|---|---|---|
| **64** | **kod** | `AppContainer.kt` bölme: 6–7 holder sınıfı, tek ajan, seri, davranış değişikliği yok |
| **65** | süreç | `tools/locks.sh` + `docs/agents/ownership.md` beyan şablonu + brief'e eklenmesi |
| **66** | süreç | pre-commit kapısı (kurulum + süre ölçümü) + AGENTS.md'ye paralel çalışma bölümü |

## F. Yöntem ve sınırlar

- Geçmiş iddiaları: `git log`, `git show --name-only`, `git log -S`; her biri yukarıda komutuyla.
- Transcript ölçümü: JSONL satırları, `message.durationMs` ve `e: file:///` / `BUILD FAILED`
  token sayımı. **Ajan transcript'leri yalnız bu makinede var** (`~/.tmp/pi-subagents-*/`), yani
  sayılar bu cihazın geçmişine ait, evrensel değil.
- 452 derleme hatasının **eşzamanlılık payı ölçülmedi** (atıf yapılamıyor); kanıtlanan vaka 1
  (`MIGRATION_2_3`). Bu belge abartmıyor: asıl kanıt, birleşik commit'ler ve hub'ın churn'ü.
- Cihaz etkileşimi yok, uygulama kodu değişmedi, commit atılmadı.
