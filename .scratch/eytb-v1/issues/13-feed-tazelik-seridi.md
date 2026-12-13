# 13: Feed — tazelik şeridi ve "yeni videolar"

**What to build:** Feed'in en üstünde "Son güncelleme: 12 dk önce" satırı ve yeni içerik varsa "Yeni videolar" düğmesi. Çocuğun "yeni bir şey var mı" sorusunu cevaplar; **trending'in yerine** geçer.

**Blocked by:** 07 (feed)

**Status:** done

**Kısmen yapıldı:** Kısmen: tazelik şeridi feed'de var ('1 kanal · son güncelleme az önce' + 'Yenile'). Eksik: 'yeni videolar' gruplaması ve yaş etiketi kuralı. **2026-12-13: ikisi de tamamlandı** (aşağıdaki Comments).

- [x] Feed'in üstünde son başarılı yenilemenin yaşı yazar ("az önce", "12 dk önce", "2 sa önce")
- [x] Yenileme sürerken şerit bunu belli eder (spinner, metin değişimi)
- [x] Yeni öğe varsa "Yeni videolar (3)" düğmesi listenin başına kaydırır
- [x] İnternet yoksa şerit bunu söyler ve son bilinen yaşı korur
- [x] Şerit, allowlist dışı hiçbir kaynaktan içerik önermez (trending/öneri yok)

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

**2026-12-13 — agent.** Bitti. Eksik olan iki şey tamamlandı: **"yeni videolar" gruplaması**
ve **yaş etiketi kuralı**. Tazelik şeridi ve "Yenile" zaten vardı, üzerine yazılmadı.

- **Gruplama** `:gate/FeedSections.kt` (yeni, saf Kotlin, Android tipi yok):
  `chronological()` tek zaman ekseni (en yeni önce, tarihsizler sonda, eşitlikte giriş sırası)
  + `feedSections(videos, since)` → `newVideos` / `olderVideos`. Sınırlar: `since == null`
  (**ilk ziyaret**) → hiçbiri yeni değil; `uploadedAt == null` → yeni **sayılmaz** (tarih
  bilinmiyorsa "yeni" iddiası kurulmaz); `uploadedAt == since` → yeni değil (damga
  "bu ana kadar gördüm"); gelecekteki tarih yeni (saat sıçraması/prömiyer görünmez kalmasın).
  9 JVM testi (`:gate` 22 → 30).
- **Son ziyaret damgası** `app/FeedVisitStore.kt` (yeni): `SharedPreferences`, **profil
  anahtarlı** (ADR-0006), tek bir an taşıyor, içerik taşımıyor. `AppContainer.lastFeedVisit()` /
  `markFeedVisited()`; `deleteProfile` bunu da temizliyor (altıncı depo).
  Arayüz okuma ve yazmayı **ayırıyor**: okuma oturum başında bir kez (bölümleme ondan),
  yazma liste çizildiğinde (IO thread'inde, `commit()` fsync'i arayüz thread'ine girmesin).
- **Yaş etiketi**: kendi biçimlendirmem **silindi** — `elapsedLabel` (`EytbChrome.kt`) kaldırıldı,
  feed şeridi ve `ChannelListStrip` artık `:gate.uploadedAtText` (ticket 22) kullanıyor.
  Böylece "az önce / 12 dk önce / 2 sa önce / 3 gün önce / 1 hafta önce" tek merdiven.
  Feed kartlarının künyesine de tarih eklendi (`kanal · 2 gün önce`), çünkü `MediaVideoCard`
  KDoc'u bunu ticket 13'e bırakmıştı.
- **"Yeni videolar (3)" hapı**: `FlowNewItemsButton` Flow'dan **kopyalandı**
  (`ui/components/shared/FlowNewItemsButton.kt`, 80 satır) + `docs/ATTRIBUTION.md` satırı.
  Yana kaydırıp kapatma, M3 Expressive küçük ölçüler ve `motionScheme` **çıkarıldı**
  (gerekçeler dosya başlığında); ikon `FlowGlyphs.ArrowUp` (projede material-icons yok).
  Görünürlük tek kaynaktan: `newCount > 0 && firstVisibleItemIndex > 0` — başa dönünce
  kendiliğinden kaybolur. Dokunuş `animateScrollToItem(0)`.
- **Şerit** dört durumu tek satırda söylüyor: taze / **yenileniyor** (14 dp spinner +
  "Yükleniyor") / **çevrimdışı** (`İnternet yok` iddiası yalnız **bütün** kanallar ağ sınıfı
  hatayla düştüyse) / hiç başarılı tur yok. Yaş yalnız **başarılı** turda tazeleniyor, yani
  başarısız turda son bilinen yaş korunuyor (`ChannelListStrip` ile aynı kural).
- **Kopyalama cümlesi**: baktığım istemciler — Flow `ui/components/shared/FlowNewItemsButton.kt`
  → **kopyaladım** (hap, ikon, fade/scale); NewPipe `local/feed/FeedFragment.kt`
  (`highlightNewItemsAfter` + `feed_new_items`) → **kopyalamadım**, çünkü eşiği "en eski
  abonelik güncellemesi" ve işareti View/`LayerDrawable` tabanlı; bizim eşiğimiz **son ziyaret**
  (profil başına) ve işaretimiz bölüm başlığı. LibreTube `MainActivity.kt:311` abonelik rozeti
  → **uymuyor** (sekme rozeti, feed bölümü değil).
- **Testler**: `:gate` 30, `:policy` 49, `:auth` 18, `:data-index` 8, `:data-extractor` 13,
  `:lists` 21, `:playback` 86, `:index-room` 96, `:download` 200 — hepsi yeşil;
  `:app:assembleDebug` yeşil.
- **Cihaz kanıtı**: `reports/ticket-13/` — `feed-op.json` (lastVisit=2026-11-15, 26 video →
  **new=3, older=23**, `ages` alanı ticket 22 metinleri) ve `dump-*.json` (damga kalıcı,
  her açılışta ilerliyor). **Ekran görüntüsü alınamadı**: aynı cihazda başka bir agent oturumu
  eşzamanlı çalışıyordu, uygulamayı dokunuşlarıyla oynatıcıya götürdü; `am start` (2) ve
  ekran görüntüsü (4) bütçesi bu çakışmada tükendi. Yeniden üretme komutları
  `reports/ticket-13/README.md`'de.
- **Kapatılmayan**: feed'in görsel doğrulaması (bölüm başlığı + hap) — yukarıdaki çakışma.
  Kod yolu ve sayılar kanıtlı; eksik olan yalnız "kendi gözünle gör" adımı.
- **Cihazda denenmeyen**: uçak modu. `offline` yolu ("çevrimdışı" + son bilinen yaşın
  korunması) kodda var ve `ChannelListStrip` ile aynı kural, ama paylaşılan cihazda ağı
  kesmek başka oturumun işini bozacağı için denenmedi.
