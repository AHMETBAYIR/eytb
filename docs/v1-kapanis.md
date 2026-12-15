# v1 kapanış — ne var, ne kanıtlandı, ne yok

Bu doküman tek soruya cevap verir: **"v1 çıkmaya hazır mı?"** — ve cevabı kanıtla birlikte.
Çubuk: `docs/adr/0009-v1-yayin-cubugu.md` (v1 = TV *hariç* her şey). TV ayrı kilometre taşı
(`docs/adr/0011`): kod yazılabilir, ama **"TV'de çalışıyor"** iddiası cihazda denenene kadar
yazılmaz.

---

## 1. Sayılar (ölçülmüş)

| | |
|---|---|
Modül | **11** (`policy · gate · auth · data-index · data-extractor · index-room · download · lists · playback · canary · app`) |
Kotlin (bizim) | **47 136 satır** |
Kopyalanan/uyarlanan (upstream) | **95 dosya · 11 507 satır** — kendi kodumuzun **%24'ü** (fork eşiği %50, ADR-0005) |
Test | **1 362 test · 0 hata** (10 modül) |
Commit | **153** |
APK | release **12,9 MB** (imzasız) · debug 19,7 MB |
Açılış | geri yükleme **107–181 ms** (`eytb-startup` thread'i) · `am start -W` **360–368 ms** |
Arama (yerel FTS) | kendi işi **5–16 ms** (medyan 6) |
İndeks sayfası | medyan **290 ms**; ağ payı **%51–57** (en pahalı yol ağ) |
Canary (gerçek YouTube) | **PASS** · 19 istek · 6,2 sn · `noAds=ok`, süreler eşleşiyor |

---

## 2. Ne var

**Politika (asıl ürün)**
- Kanal allowlist · günlük bütçe · program penceresi · kanal başına tavan — **profil başına**
  (her profil bir çocuk, ADR-0006)
- **İçerik kapısı** tek yol (ADR-0001): kanalı izinli olmayan video **hiçbir yoldan** oynamaz —
  arama, kanal listesi, kuyruk, indirme, öneri dahil
- Denetim kaydı (ret gerekçeleri), ebeveyn PIN'i (PBKDF2 + deneme merdiveni + yeniden kilitlenme),
  **PIN değiştirme** ve **tüm veriyi sıfırlama**

**İçerik**
- Feed (sıralama + öneri: **izinli havuz içinde**, dışarıdan keşif yok, ADR-0008)
- Arama — **çevrimdışı**, yerel indeks üzerinde, kanal adıyla da bulur
- Kanallar (Flow'un kanal sayfası: Videolar · Canlı · Oynatma listeleri · Hakkında; listeler
  kitaplığa kaydedilebilir — **izin vermez**, ADR-0007)
- Geçmiş (silme **ebeveyne** ait) · Listeler (yerel + kaydedilen kanal listeleri + **kanal içe aktarma**)
- Oynatıcı: hız 0,5×–2× · altyazı · kalite menüsü (AV1 → VP9 → H.264, çözünürlük önce) ·
  sessizlik atlama · canlı yayın (`CANLI`, seek/hız/indirme yok) · DVR indirilebilir
- İndirme: çözünürlük/kodek/ses-only seçenekleri · **iz demeti** modeli (mux yok, ADR-0010) ·
  kesinti kurtarma, yer ön kontrolü, kuyruk
- Arka planda ses yok · reklam yok (**yapısal**: MPD'yi biz üretiyoruz, test altında — ticket 25)

**Arayüz**
- Flow üslubu (koyu tema varsayılan, turuncu bölüm etiketleri) — 95 dosya kopya/uyarlama
- Beş sabit sekme · yatayda **gezinme rayı** (≥600 dp) · ızgara (genişliğe göre 1–3 sütun)
- **Tablet çift panel** (Kanallar ≥900 dp, Listeler ≥840 dp) + okuma ölçüsü ≤720 dp
- İlk açılış tanıtımı: iki ekran + **`Atla`** (tek dokunuşta hepsi) + ebeveynden yeniden açma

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
Sıfırlama | `stores:8 files:10 failed:[]`, eski PIN reddediliyor, veri boş |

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
**İmzalı APK** | Ürün sahibi imzalama zamanını kendisi söyler. Mekanizma hazır: `signing.gradle.kts` ortam değişkeni okur, parola yoksa imzasız derler, keystore `~/.eytb-keys/`, repoda sır yok |
**Arka planda oynatma** (32) | Fotoğrafı çekilmiş gelecek özelliği; v1'de düğme yok, `backgroundPlaybackAllowed` bayrağı bekliyor |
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
- **Keep-alive kazancı kanıtlanmadı**: `HttpsFetcher` başarı yolunda `disconnect()`
  çağırmıyor ve kod kalıyor (Android'de `disconnect()` soketi kapatır); ancak "video başına
  6 istek × 100–250 ms ek el sıkışma" iddiası JVM (JDK 21) ölçümünde eski ve yeni kodu
  ayırt etmediği için **kanıtlanmamış** sayıldı ve cihazda ölçülmeyecek (bilinçli karar).

---

## 6. Çıkarım

```bash
export ANDROID_HOME=/data/data/com.termux/files/usr/opt/android-sdk
./gradlew :app:assembleDebug            # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease          # imzasız: app-release-unsigned.apk (~12,9 MB)
./gradlew :canary:run                   # gerçek YouTube'a karşı: PASS değilse release DURUR
./gradlew :policy:test :gate:test :auth:test :data-index:test :data-extractor:test \
          :index-room:testDebugUnitTest :download:testDebugUnitTest :lists:test \
          :playback:test :app:testDebugUnitTest        # 1 362 test
```

**İmza** (ürün sahibi kararı): `KEYSTORE_PATH` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` ortam
değişkenleriyle; parola yoksa derleme imzasız çıkar — sessizce hatalı bir "imzalı" APK üretmez.
