# 14: Kalan süre rozeti ve duruş/kilit ekranı

**What to build:** Çocuk kalan süresini görür; süre bitince uygulama kilitlenir ve **azarlamayan** tek cümlelik bir ekran çıkar. Video durur, ama uygulama "ceza" gibi davranmaz.

**Blocked by:** 08 (bütçe + oturum muhasebesi)

**Status:** done (tek açık doğrulama aşağıda: PIN'li uzatma uçtan uca)

**Kısmen yapıldı:** Kısmen: kalan bütçe rozeti feed'de ve oynatıcıda var ('78 dk'); bütçe dolunca oynatma duruyor (cihazda kanıtlı). Eksik: duruş/kilit ekranının görsel doğrulaması — ekran görüntüsü hiç alınamadı. **2026-12-13: alındı** — `reports/ticket-14/` (kilit ekranı iki gerekçeyle, geri tuşu, kilit kalkışı). Aşağıdaki Comments.

- [x] Feed başlığında ve oynatıcıda kalan süre rozeti ("21 dk kaldı"), saniye saniye yanıp sönmez
- [x] Süre dolunca oynatma durur ve kilit ekranı çıkar; geri tuşu kilidi açmaz
- [x] Kilit ekranı tek cümle + tek düğme; `DenyReason` → Türkçe metin eşlemesi
- [ ] PIN ile veli girebilir, süre ekleyebilir; kilit kalkar
- [x] Program penceresi dışında da aynı kilit (farklı cümle)
- [x] Kırmızı/uyarı ikonu/ses yok; ton bilgilendirici

## Kopyalama kuralı (ADR-0005 — varsayılan yol)

Bu işi yaparken **önce mevcut istemcilerde karşılığını ara**: `references/flow` (asıl kaynak),
`references/newpipe`, `references/libretube`. Bir istemcide bu işin mantıklı bir karşılığı varsa
**kopyala ve uyarla** — sıfırdan yazmak değil:

- kaynak + lisans başlığı dosyanın başına (`Kaynak: Flow (GPL-3.0), <yol>`),
- kullanmayacağımız özellikleri **sil** (ölü kod bırakma),
- veri modelini bizim DTO'ya eşle (iki model yan yana yaşamaz),
- `docs/ATTRIBUTION.md`'ye satır ekle,
- filtre: izin verilmeyen videoya **yeni bir yol** açıyor mu? Açıyorsa kopyalama, gerekçesini yaz.

**Karşılığı yoksa** sıfırdan yaz — ama raporunda **"şu istemcilere baktım, karşılığı yok / uymuyor,
şu yüzden"** diye tek cümle yaz. Bu cümle yoksa iş eksik sayılır.

## Comments

### 2026-12-13 — görsel doğrulama tamamlandı (cihaz: `localhost:5555`, Android 16)

Kanıt dosyaları: `reports/ticket-14/` (README + 3 ekran görüntüsü + 6 dump).

| İddia | Kanıt |
|---|---|
| Kilit **tek cümle + tek düğme**, kırmızı/ikon/ses yok | `01-kilit-butce.png` |
| Bütçe 0 → kilit (`BUDGET_EXHAUSTED`) | `01-dump-kilit-butce.json` |
| Pencere dışı → **aynı kilit, farklı cümle** (`OUTSIDE_SCHEDULE`) | `02-kilit-pencere.png` + `02-dump-kilit-pencere.json` |
| **Geri tuşu kilidi açmıyor** | `input keyevent 4` → launcher öne geçti, süreç ayakta ve `05-dump-geri-sonrasi.json` hâlâ `BUDGET_EXHAUSTED`; yeniden açılışta kilit aynı cümleyle geri geldi |
| Süre geri verilince kilit **kalkıyor** | `04-dump-kilit-kalkti.json` (`lockReason="-"`) + `03-rozet-kilit-kalkti.png` (feed, rozet "48 dk") |
| Ekrandaki cümle = kapının cümlesi | dump'taki `refusal` alanı ekran görüntüsüyle birebir; tek kaynak `DenyTexts.kt` |

**Kod:** `LockScreen`'deki "mola" etiketi kaldırıldı — madde "tek cümle + tek düğme" diyor,
tasarım §4 tablosu etiket saymıyor. KDoc'a geri tuşu davranışı yazıldı (kilit **politika
durumu**; ekran bayrağı olmadığı için geri tuşu onu açamaz).

**Test:** `app/src/test/kotlin/dev/eytb/DenyTextsTest.kt` — 8 test, `:app:testDebugUnitTest` yeşil.
Kilitlediği değişmezler: her `DenyReason` boş olmayan tek cümleye eşlenir; gerekçeler
birbirine karışmaz (bilinçli istisna `NO_BUDGET`/`NO_SCHEDULE`); ret **ağ/kaynak arızası dili
taşımaz** (ağ, internet, bağlantı, http, 403, codec, manifest, hata, yasak, ceza…); süre
retti pencere açılışını yazar; pencere yokken de cümle kurulur.

**Kopyalama:** baktığım istemciler — Flow
`ui/screens/settings/wellbeing/TimesUpScreen.kt` (+ `notification/DailyLimitGuard.kt`):
gövdesi **kimlik doğrulamasız "İzlemeye devam et"** (`guard.extend()`), yani günlük bütçeyi
tek dokunuşla açan tam da yasak olan şey → **kopyalanmadı**; kalanı ortalanmış kart + tek
metin + düğme, ikonu tasarım §4 yasaklıyor. LibreTube ve NewPipe'ta günlük sınır / "time's
up" ekranı **yok** → karşılığı yok. `docs/ATTRIBUTION.md` değişmedi (yeni kopya yok).

**Açık kalan tek şey:** kilitli ekrandan **PIN girip** Ebeveyn → Süre → uzat zincirinin
uçtan uca denenmesi. Cihazdaki PIN bilinmiyor ve köprüde `unlock` op'u bilinçli olarak yok.
Zincirin son halkası ölçüldü: bütçe 0→60 yazıldığında (veli "Süre" ekranının çağırdığı **aynı**
yazma yolu, `AppContainer.saveBudget`) kilit aynı saniye kalktı (`04-dump`). Yani mekanizma
kanıtlı, PIN girişi değil.

**Rozetin oynatıcı tarafı** bu oturumda yeniden görüntülenmedi (ekran görüntüsü bütçesi);
`EytbPlayerScreen.kt:347-353` değeri 10 sn'de bir okuyor ve metin tam dakika olduğu için
yazı en fazla dakikada bir değişir — "saniye saniye yanıp sönmez" yapısal olarak sağlanıyor.

**Debug köprüsü notu:** `op budget` bugün `store.saveBudget` çağırıyor (`AppContainer.saveBudget`
değil), yani `revision` artmıyor ve süpervizör dürtülmüyor → uygulama **önplanda değilken**
alınan `dump` bayat kilit gerekçesi gösterebilir (`07-dump-bayat-neden-ornek.json`). Kullanıcıya
görünen bir hata değil: döngü yalnız önplandayken döner ve önplana dönüşte
`onVisibilityChanged → poke()` gerekçeyi aynı saniye tazeler. Bu ticket'ta köprüye dokunulmadı.
