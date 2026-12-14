# Ajanlarda dosya sahipliği — protokol (ticket 65)

İki-üç ajan aynı checkout'ta yazarken sahipliği her dispatch'te yeniden konuşmayı bitiren
protokol. Gerekçe ve ölçüm: `docs/research/agent-concurrency.md` §B, §D. Bu protokolün
kapatmadığı tek hata sınıfı için kapı: `.githooks/pre-commit` (ticket 66, §5).

Hedef: "kimse sürpriz yapmasın" değil — **çakışma görünür olsun ve yarım iş commit'e
süpürülmesin**. Ölçülen maliyet gerçek: `AppContainer.kt` commit'lerin %21,6'sında
(29/134) ve hiçbir zaman tek başına dokunulmadı; iki commit iki ticket'ı birleştirmek zorunda
kaldı (`6e24099`, `21f550b`); bir commit yarım dosyayı aldı (`49c5c88`).

## 1. Yazma kümesi beyanı — brief'e **aynen** giren parça

Her ajan brief'i bu blokla biter. Boşluklar doldurulur, blok silinmez.

```markdown
## Yazma kümesi (beyan) — zorunlu

You own: <dosya/dizin listesi>
Do not touch: <dosya/dizin listesi>

Salt-okunur: <okurum, yazmam>
Kilit alacağım hub dosyalar: <yol ya da "yok">
İzolasyon: aynı ağaç | worktree        # hub dosyaya yazıyorsam: worktree
Bittiğinde ağaç: YEŞİL                 # kırmızı bitirirsem iş gelmez
```

**Beyan dışına yazmak ihlaldir** — "küçük bir düzeltme", "bir satır", "sadece import" dahil.

### Beyan dışı bir dosyaya ihtiyaç duyduğunda

1. **Dur ve raporla.** Cümle şablonu: *"`<yol>` bana lazım ama sahibi ben değilim: kapsamı
   genişlet ya da dosyayı önce sen bitir."* Devam etme.
2. **Yazma.** Yorumla, geçici yamayla, `Foo2.kt` kopyasıyla veya "sonra taşırım" yoluyla
   ihtiyacı karşılama — kopya, iki kaynak demektir; ikisi de sonra ayrışır.
3. **Salt okuma ihtiyacı için durma:** okumak serbesttir, yazmak değil. Değişmesi gerekiyorsa 4.
4. **Değişmesi gerekiyorsa** dosyayı sahibinden iste; sahibinden devralınan dosya için kilit
   `release --force` ile alınır ve brief'e *"X artık bende"* satırı düşülür.

## 2. Worktree ne zaman

**Kural: yazma kümesi bir hub dosyaya değiyorsa ajan `isolation: worktree` ile koşar.**

| Durum | İzolasyon | Sebep |
|---|---|---|
| Beyan ∪ hub = yok | aynı ağaç | sıcak Gradle önbelleği; yazma yoksa kapı ~1 s |
| Beyan bir hub dosya içeriyor | **worktree** | aynı dosyaya eşzamanlı yazmayı tamamen keser |
| Kilit dolu (exit 2) | **worktree** | bekleme yok; kilit kararın *girdisi* |
| İki ajan aynı dosyanın iki bölümü | **worktree** | kilit dosya granülerliğinde; bekleme yerine ayır |

Bugünkü hub: `app/src/main/kotlin/dev/eytb/AppContainer.kt` (1873 satır, 19 bölüm, commit'lerin
%21,6'sı). Ticket 64 onu holder sınıflara böldüğünde **holder dosyaları normal dosya sayılır**;
hub olmaktan çıkarlar.

**Yarınki hub'ı bulmanın tek komutu** (en çok dokunulan yol = en riskli yol):

```bash
git log --format=%H --name-only | sort | uniq -c | sort -rn | head
git log --oneline -- app/src/main/kotlin/dev/eytb/AppContainer.kt | wc -l   # tek dosya sayımı
```

İlk komutun ilk satırı bir **yol** ise ve o yolu beyanına koyacaksan: worktree.

Worktree'nin bedeli ölçüldü: ayrı `build/` dizini ve ayrı Gradle önbelleği → **ilk derleme
180 s'ye kadar** (soğuk). Bu, çakışma maliyetine karşı bilinçli ödenen bedel; artırmak yerine
kök nedeni (hub dosyayı bölmek) bitirmek esastır.

## 3. Kilit — **girdi**, zorlama değil

`tools/locks.sh` (`flock` + `.git/eytb-locks/`, çalışma ağacını kirletmez, commit'e girmez):

```bash
tools/locks.sh acquire app/src/main/kotlin/dev/eytb/AppContainer.kt --owner agent-a --purpose "ticket 61"
tools/locks.sh status  app/src/main/kotlin/dev/eytb/AppContainer.kt   # 0 boş · 2 tutuluyor
tools/locks.sh list                                                   # tüm kilitler + sahip/yaş
tools/locks.sh release app/src/main/kotlin/dev/eytb/AppContainer.kt --owner agent-a
```

- **TTL 3 saat** (varsayılan; `--ttl saniye`). Bir ajan turu bundan uzun sürmemeli.
- **Bayat kilit devralınır**: yaş ≥ TTL ise `acquire` **başarılı** olur ve stderr'e
  `BAYAT kilit devralındı` yazar. "Kilit kaldı" diye iş durmaz.
- `release` **yabancı sahiple reddedilir** (exit 2); `--force` yalnız devralınan dosya için.
- Yol doğrulama: mutlak yol, `..` ve `[A-Za-z0-9._/-]` dışı karakter **reddedilir**.
- **Kilit zorlayıcı değil.** `acquire` çağırmayan ajanı hiçbir şey durdurmaz. Kilit yalnız
  "önce kim" sorusunu cevaplar ve çakışmayı *görünür* kılar. Bu yüzden:
  **exit 2 → bekleme, worktree'ye geç.** Kilit, worktree kararının girdisidir, kendisi
  izolasyon sayılmaz.

## 4. Kapsanmayan hata: **arayüz kayması**

İki ajan *ayrık* kümelere yazar (A: `PlaybackRuntime` imzasını değiştirir, B: `PlaybackService`
çağrı yerini eski imzayla bırakır). Kilit görmez (kilit yok), worktree görmez (her ağaç kendi
içinde derlenir), metinsel birleşme **temiz** geçer, ağaç **semantik olarak kırmızı** olur.

İki savunma, ikisi de zorunlu:

1. **Beyanda imza değişikliği duyurusu.** Ajan paylaşılan bir tipin (`ContentSource`,
   `PlaybackRuntime`, model/DTO sınıfları, `:app` adaptör arayüzleri) **imzasını** değiştirecekse
   bunu brief'inde `İmza değişikliği: <tip>.<üye>(...) : <eski> → <yeni>` satırıyla yazar.
   Orkestratör bunu eşzamanlı ajanın brief'ine taşır; taşıyamıyorsa işi **serileştirir**.
2. **Orkestratör, birleşmiş çifti commit etmeden önce tam paketi koşar.** Hızlı alt küme
   (`:app:assembleDebug :policy:test :gate:test`) yetmez; birleşmiş işte:

   ```bash
   ./gradlew :policy:test :gate:test :auth:test :data-index:test :data-extractor:test \
             :lists:test :playback:test :app:assembleDebug --offline
   ```

   Pre-commit kapısı bunu *her* commit'te koşmaz (yavaş); bu, **orkestratörün** işi. Kapı son
   savunma hattı, tek savunma değil.

## 5. Commit kuralları

- **Ajan çalışırken `git add -A` YASAK.** Yol açıkça verilir: `git add <dosyalar>`. `-A`,
  paralel ajanın *yarım* işini süpürür (`49c5c88`).
- Commit'ten önce `git status --short` okunur ve **beyan edilen yazma kümesiyle** karşılaştırılır.
  Beyan dışı dosya varsa commit **atılmaz**; o dosya ya o ajanın ya da bilinmeyen.
- Commit mesajı **ölçülen** şeyi yazar (test adı, süre, cihaz çıktısı, sayı). "Düzeltildi"
  kanıt değildir.
- **Kapı kurulu mu?** `git config core.hooksPath` → `.githooks` olmalı. Değilse:
  `tools/install-hooks.sh` (idempotent). Kapı yoksa kırmızı ağaç commit'ten geçer; sessiz
  bozulma tam olarak burada olur.
- **Kapı acil durumda atlanır:** `SKIP_GATE=1 git commit ...`. Bu bir kaçış kapısıdır, alışkanlık
  değil; kullanıldıysa commit gövdesine *"kapı atlandı: <sebep>"* yazılır.
- Kapı **çalışma ağacını** derler, index'i değil; bu yüzden "ajan bitmeden commit yok" kuralı
  hâlâ geçerlidir.
