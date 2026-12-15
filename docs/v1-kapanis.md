# v1 kapanış — ne var, ne kanıtlandı, ne yok

Bu doküman tek soruya cevap verir: **"v1 çıkmaya hazır mı?"** — ve cevabı kanıtla birlikte.
Çubuk: `docs/adr/0009-v1-yayin-cubugu.md` (v1 = TV *hariç* her şey). TV ayrı kilometre taşı
(`docs/adr/0011`): kod yazılabilir, ama **"TV'de çalışıyor"** iddiası cihazda denenene kadar
yazılmaz.

---

## 1. Sayılar (ölçülmüş)

| | |
|---|---|
Modül | **12** (`policy · gate · auth · data-index · data-extractor · index-room · download · lists · playback · crash · canary · app`) |
Kotlin (bizim · `main`, `ui/flow` hariç) | **41 678 satır** — testler **25 907 satır** |
Kopyalanan/uyarlanan (Flow, `ui/flow`) | **89 dosya · 10 805 satır** — tüm `main`'in **%21'i** (fork eşiği %50, ADR-0005) |
Test | **1 092 test · 0 hata** (11 modül; `:playback:testReleaseUnitTest` aynı 185'i ikinci kez koşar → 1 277 koşum) |
Commit | **186** |
APK | release **13,1 MB** (imzasız: 13 715 040 B) · debug **19,0 MB** (19 924 007 B) |
Açılış | geri yükleme **107–181 ms** (`eytb-startup` thread'i) · `am start -W` **360–368 ms** |
Arama (yerel FTS) | kendi işi **5–16 ms** (medyan 6) |
İndeks sayfası | medyan **290 ms**; ağ payı **%51–57** (en pahalı yol ağ) |
Canary (gerçek YouTube) | 2026-12-15: **FAIL (ağ)** — YouTube RSS ucu HTTP 503 döndürüyor (curl 3/3, `Error 503`); önceki PASS: 19 istek · 6,2 sn · `noAds=ok`, süreler eşleşiyor |

---

## 2. Ne var

**Politika (asıl ürün)**
- Kanal allowlist · günlük bütçe · program penceresi · kanal başına tavan — **profil başına**
  (her profil bir çocuk, ADR-0006)
- **İçerik kapısı** tek yol (ADR-0001): kanalı izinli olmayan video **hiçbir yoldan** oynamaz —
  arama, kanal listesi, kuyruk, indirme, öneri dahil
- Denetim kaydı (ret gerekçeleri), ebeveyn PIN'i (PBKDF2 + deneme merdiveni + yeniden kilitlenme;
  doğrulama **ana thread'de değil**), **PIN değiştirme** ve **tüm veriyi sıfırlama**
- **Saat**: saat dilimi cihaz düzeyinde sabit (PIN ile; cihazın dilimini değiştirmek pencereyi
  kaydırmaz); güvenilir saate sunucu `Date` başlığıyla **üst sınır** (yeni istek/veri yok);
  **yeni gün yalnız doğrulanmış zamanla** açılır; çevrimdışı ev için PIN vanası (ADR-0012, ticket 78-79)
- Taze kurulumda **tek profil** (`Varsayılan`); seçici yalnız ikinci profil elle eklenince

**İçerik**
- Feed (sıralama + öneri: **izinli havuz içinde**, dışarıdan keşif yok, ADR-0008)
- Arama — **çevrimdışı**, yerel indeks üzerinde, kanal adıyla da bulur · indeks derinliği **2000**
  video/kanal (500 değil; mevcut kanallar otomatik yükselir) · eski indeksler için 3→4 onarım göçü
- Kanal tazelik probu **RSS** (tek GET ~1,9 KB; eski `latestUploads` ~45 KB / 2 istek yedek)
- Kanallar (Flow'un kanal sayfası: Videolar · Canlı · Oynatma listeleri · Hakkında; listeler
  kitaplığa kaydedilebilir — **izin vermez**, ADR-0007)
- Geçmiş (silme **ebeveyne** ait) · Listeler (yerel + kaydedilen kanal listeleri + **kanal içe aktarma**)
- Oynatıcı: hız 0,5×–2× · altyazı · kalite menüsü (AV1 → VP9 → H.264, çözünürlük önce) ·
  sessizlik atlama · canlı yayın (`CANLI`, seek/hız/indirme yok) · DVR indirilebilir
- İndirme: çözünürlük/kodek/ses-only seçenekleri · **iz demeti** modeli (mux yok, ADR-0010) ·
  kesinti kurtarma, yer ön kontrolü, kuyruk
- **Arka planda oynatma düğmesi** (ADR-0013, ticket 84): oynatıcıda `Arka planda oynat` →
  görüntü kapanır yalnız ses çalar, ekran kapalı/arka planda sürer, bildirimde **duraklat** ve
  **durdur**; süre **bütçeye sayılır**, bütçe/pencere bitince ya da video bitince durur + bildirim
  kalkar; oynatma başına (kalıcı değil); `Görüntüye dön` ile video geri gelir
- Reklam yok (**yapısal**: MPD'yi biz üretiyoruz, test altında — ticket 25)

**Arayüz**
- Flow üslubu (koyu tema varsayılan, turuncu bölüm etiketleri) — 95 dosya kopya/uyarlama
- Beş sabit sekme · yatayda **gezinme rayı** (≥600 dp) · ızgara (genişliğe göre 1–3 sütun)
- **Tablet çift panel** (Kanallar ≥900 dp, Listeler ≥840 dp) + okuma ölçüsü ≤720 dp
- İlk açılış tanıtımı: iki ekran + **`Atla`** (tek dokunuşta hepsi) + ebeveynden yeniden açma
- **Tanılama raporu** (ticket 80): ebeveyn "Dışa aktar" → tek düz metin dosya (`eytb-tanilama.txt`,
  9 bölüm, kanal adı+kimlik, sayılar) paylaşım sayfasıyla; **izleme geçmişi/başlık/arama asla yok**
- **Güncellemeleri denetle** düğmesi (ticket 81): tarayıcıda GitHub Releases sayfası; uygulamada
  **ağ kodu yok**, otomatik denetim yok (ADR-0014)
- **Çökme raporu** (yerel, kırmızılandırılmış; otomatik gönderim yok) + **log'larda** video/kanal
  kimliği ve URL yok (`LogRef`)

---

## 3. Nasıl kanıtlandı

**Test** — 1 362 birim/entegrasyon testi; politika, kapı, arama, indirme, oynatma, listeler
Android'siz modüllerde koşuyor. Ağ yok iddiası **sınıf taramasıyla** doğrulanıyor (indeks ve
sıralayıcı modüllerinde `java/net`/`okhttp` yok).

**Cihaz** (localhost:5555, Android 16, arm64) — `tools/ui.sh` + `op` köprüsü ile:

| Kanıt | Sonuç |
|---|---|
Döndürme (oynatırken) | oynatıcı korunuyor, aynı `ActivityRecord`, `position 18 953` |
Durdurma hunisi | çıkışta `STOPPED` + **bildirim 0** + log `durdurma hunisi` |
Altyazı | çökme yok (eski hata: `Legacy decoding is disabled`) |
Kalite menüsü | 5 seçenek; geçişte konum korunuyor (202 663 → 202 656) |
AV1 | `c2.qti.av1.decoder` ×8, FATAL yok |
İndirme (iz demeti) | webm video + mp4 ses, 178 MB, `MergingMediaSource`, VP9+AAC oynuyor |
İndirme kesintisi | `am force-stop` → satır `FAILED`, `.part` korundu, `.mp4` yok |
İçe aktarma | `@veritasium` eklendi (3→4 kanal, 714 video indekslendi), sonra geri alındı |
Kanal adı yoksa | `K Kanal` (ham `UC…` hiç görünmüyor), ad gelince tazeleniyor |
Tanıtım | `tanitim` → `Atla` (48 dp) → `ilk-kurulum`, `intro.seen=true` |
Tablet | 910 dp'de ray + kanal listesi + sağ panel ("Kanal seç") |
Arama | `kurzgesagt` → 100 sonuç, hepsi **kanal adı** eşleşmesinden |
Sıfırlama | `stores:8 files:10 failed:[]`, eski PIN reddediliyor, veri boş; sonrası **tek profil Varsayılan** (`default`) |
Arka planda oynatma (84) | `Arka planda oynat` → `Görüntüye dön`; HOME → `media_session state=PLAYING(3)`, bildirimde **Durdur**; `EytbSession: önplan=false ses=true sayılıyor=true`, `bütçe yazıldı (arka plan): tüketilen=35432ms`; medya tuşu PAUSED↔PLAYING; bayrak kapalıyken BACK → `STOPPED`, servis 0 |
Tanılama raporu (80) | Ebeveyn → Dışa aktar → `com.android.intentresolver/ChooserActivityLauncher`; kartta `Hazır: eytb-tanilama.txt (700 B)` |
Güncelleme düğmesi (81) | `START u0 {act=VIEW dat=https://github.com/...}` → URL işleyici öne geldi |
Kilitliyken tarama | 06:49 `OUTSIDE_SCHEDULE`: sayfalar ağdan çekildi (Yusuf İpek 500 → 715 = liste bitti; Kuran Mektebi 2000/2000); düzeltme öncesi 2 ms'de "hazır" (0 istek) |
İndirme servisi | FGS `isForeground=true` id 209; tamamlanma `READY` + terminal bildirim; sıra bildirimi 210; iptal **5 ms** → `QUEUED`, `.part` korunur, servis kapanır |

**Ölçüm/denetim**
- `docs/research/` altında 11 araştırma (indeks, mimari, TV/tablet, onboarding, ajan verimliliği,
  çakışma, UI denetimi) — her biri **sayıyla**
- `docs/parity/PLAN.md`: 20 maddenin tamamı kapandı
- `docs/design/audit-v1.md`: erişilebilirlik denetimi (48 dp, TalkBack, çift dokunma)
- Ön-commit kapısı: `:app:assembleDebug + :policy:test + :gate:test` — sıcak **~1 s**

---

## 4. Ne **yok** (bilinçli)

| Yok | Neden |
|---|---|
**Android TV** (55/56/57) | Cihaz yok → iddia yazılmaz (ADR-0011). Kod yazılabilir, ayrı kilometre taşı |
**İmzalı 0.2.0 + kamu deposu** | **Sıradaki son adım** (ticket 82): depo temizliği (ekran görüntüleri dışarı, çocuk adı → "Deniz", geçmiş bir kez yeniden yazılır), `AHMETBAYIR/eytb` push, imzalı 0.2.0 + `SHA256SUMS`. Ürün sahibinin anahtar yedeğinden **sonra** |
**R8 / küçültme + tam CI** | Ertelendi (ürün sahibi kararı); cihazda derleme yükü ağır, CI'da yapılır. CI'da şu an yalnız canary var |
SponsorBlock / DeArrow / Shorts / topluluk / yorum / beğeni / giriş / senkron / Cast | ADR kapsamı dışı (Cast ayrıca **lisans**: kapalı kaynak) |

---

## 5. Bilinen sınırlar (dürüst liste)

- **Ekranda görülmemiş, durum düzeyinde kanıtlı**: feed kaydırma koruması, listeden çıkarma
  "Geri al" akışı.
- **Cihazda üretilemeyen**: yabancı uid'den köprü reddi (ikinci uid yok — birim testi),
  kodek hata kartı, `>=4 600 ms` ilk indeks sayfası (bir kez ölçüldü, tekrar üretilemedi).
- **API < 34**: köprü koruması `android.permission.DUMP` ile; `getSentFromUid()` o sürümlerde
  yok — kod katmanı etkisiz, izin katmanı tek savunma.
- **DVR indirmesi**: yol hazır, ama bitmiş canlı yayın bulunamadığı için yalnız JVM'de kanıtlı.
- **`:app` içinde hâlâ büyük dosyalar** (EytbRoot, ParentScreen) — holder bölünmesi
  AppContainer'ı 1873 → 841 satıra indirdi; sırada UI dosyaları var.
- **Cihaz kanıtı bekleyenler**: arka planda **bütçe bitince** durma + bildirimin kalkması (birim
  testli, cihazda üretilmedi); TalkBack anonsları; PIN hash sırasında arayüz akıcılığı; sıfırlama
  sonrası defter dosyalarının oluşmadığının dosya düzeyinde kanıtı (`run-as` bu cihazda SELinux
  tarafından reddediliyor); tanılama dosyasının cihazda okunması (boyut/başlık UI'da görüldü).
- **Canary ağı**: 2026-12-15'te YouTube RSS ucu HTTP 503 döndürdüğü için canary kırmızı (bizim
  kod değil — curl de 503). Kanal tazelik probu bu durumda eski `latestUploads` yedeğine düşer.
- **Keep-alive kazancı kanıtlanmadı**: `HttpsFetcher` başarı yolunda `disconnect()`
  çağırmıyor ve kod kalıyor (Android'de `disconnect()` soketi kapatır); ancak "video başına
  6 istek × 100–250 ms ek el sıkışma" iddiası JVM (JDK 21) ölçümünde eski ve yeni kodu
  ayırt etmediği için **kanıtlanmamış** sayıldı ve cihazda ölçülmeyecek (bilinçli karar).

---

## 6. Çıkarım

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
./gradlew :app:assembleDebug            # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease          # imzasız: app-release-unsigned.apk (~13,1 MB)
./gradlew :canary:run                   # gerçek YouTube'a karşı: PASS değilse release DURUR
./gradlew :policy:test :gate:test :auth:test :data-index:test :data-extractor:test :crash:test \
          :index-room:testDebugUnitTest :download:testDebugUnitTest :lists:test \
          :playback:test :app:testDebugUnitTest        # 1 092 test (11 modül)
```

**İmza** (ürün sahibi kararı): `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` ortam
değişkenleriyle; parola yoksa derleme imzasız çıkar — sessizce hatalı bir "imzalı" APK üretmez.
