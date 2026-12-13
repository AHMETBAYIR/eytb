# UI ve özellikler **kopyalanarak** alınır (yeniden yazılmaz)

Ürün sahibi kararı: mevcut açık kaynak istemcilerin **UI kodu** ve **ek özellikleri**, sıfırdan yazılmak yerine **kopyalanıp uyarlanarak** alınır — özellik çıkarılır, veri modeli bizimkine eşlenir, atıf verilir. Gerekçe: elle yazdığımız token taklidi Flow'un *görünümünü* veriyor ama *his*ini vermiyor (aralıklar, scrim yüzdeleri, dokunma geri bildirimi); ayrıca her yeniden yazım bir hata fırsatı.

Bugüne kadar politika tersiydi: *"bir fikir alınacaksa kaynak okunur, kod yazılmaz."* Bu ADR onu değiştiriyor.

## Lisans sonucu — ve neden yalnızca v3

Kopyalanacak projelerin lisansları **aynı değil**:

| Proje | Lisans | Kaynak |
|---|---|---|
NewPipe | GPL-3.0 (başlıklarda "sonraki sürümler" klozu) | `references/newpipe` |
**LibreTube** | **GPL-3.0 (yalnız v3)** | kaynak başlıklarında sonraki sürüm klozu yok |
**Flow** | **GPL-3.0 (yalnız v3)** | `README.md` "GNU General Public License v3 (GPLv3)" |
WizeStream | GPL-3.0-or-later | `README.md` "version 3 or later" |

"Yalnız v3" kod birleşik esere girdiğinde, eser **v3 ile** dağıtılabilir; "sonraki sürümlere otomatik geçiş" bildirimi artık doğru olmaz. Flow'un UI'ı bizim asıl almak istediğimiz şey olduğu için:

> **eytb'nin lisansı `GPL-3.0` (tam olarak v3) olarak bildirilir.** Sonraki sürümlere otomatik geçiş klozu kaldırılır.

Karşılıkları birbiriyle aynı olmalı: F-Droid metadata'sı `GPL-3.0-only` ("tam olarak v3"nün SPDX karşılığı), `LICENSE` GPLv3 metni, kopyalanan dosyaların başlığı `eytb GPL-3.0 (tam olarak v3)`, fastlane açıklaması "GPL-3.0 (tam olarak sürüm 3)".

Bunun pratik maliyeti yok: proje özgür yazılım kalır, kaynak yayınlanır, extractor'ın GPL-3 şartı karşılanır. Tek kayıp, ileride GPL-4 çıkarsa otomatik geçiş hakkı — ki bu bir üstünlük değil, bir tercih.

## Kurallar

1. **Kopyala, sonra çıkar.** Dosya alınır; bizde olmayan özellikler (co-watch, sosyal, oynatma listesi, indirme durumu, görüntüleme/yorum sayıları) **silinir**. Kullanılmayan kod bırakmak, kopyalamanın tek gerçek riski.
2. **Veri modelini eşle.** Kaynağın modeli (`Flow.Video`, NewPipe `StreamInfoItem`) bizim DTO'muza bağlanır; iki model yan yana yaşamaz.
3. **Başlık zorunlu.** Her kopyalanan dosyanın başına:
   ```
   /*
    * Kaynak: <proje> (<lisans>), <yol>
    * eytb'ye uyarlanmıştır: paket, veri modeli, özellik çıkarımı.
    * eytb GPL-3.0. Ayrıntı: docs/ATTRIBUTION.md
    */
   ```
4. **`docs/ATTRIBUTION.md` güncellenir** — dosya listesi, kaynak yol, hedef yol, satır sayısı.
5. **Kapıyı atlayan kod kopyalanmaz.** Bir istemcinin oynatma yolu `ContentSource`/`GatedContentSource` dışına çıkıyorsa, o kısım **kopyalanmaz** (ADR-0001). Kopyalarken en sık yapılan hata bu: `PlayerView`'a doğrudan URL vermek.
6. **`:policy`, `:gate`, `:auth`, `:data-index` kopyalanmaz.** Bu modüller bizim ürünümüzün farkı; onlarda kopyalanacak bir şey yok (hiçbir istemcide karşılığı yok).

## Considered Options

- **Yalnız sonraki sürüm klozu olan projelerden kopyala** (NewPipe, WizeStream): lisans bildirimi değişmez, ama Flow'un UI'ı — asıl istediğimiz — dışarıda kalır.
- **Hiç kopyalamadan token'lardan yeniden yaz** (bugüne kadarki yol): lisans sorunu yok, görsel kalite düşük ve her ekran yeniden hata fırsatı. Reddedildi.

## Consequences

- `AGENTS.md` ve ADR-0002'deki eski lisans bildirimi (sonraki sürümlere geçiş klozlu) **`GPL-3.0`** olarak düzeltilir.
- Kopyalama listesi büyüdükçe `docs/ATTRIBUTION.md` bakım yükü olur; her kopyalama commit'inde güncellenmelidir.
- Bir istemcinin kodu bizim mimarimize uymuyorsa (ör. Hilt enjeksiyonu), **sunumsal parçalar** alınır, ekranın kendisi yazılır. Kopyalama bir dogma değil, varsayılan.

## Ek karar (ürün sahibi): **politikaya aykırı olmayan her şey kopyalanır**

Flow deposu `references/flow` altında klonlu (commit `1ee128f`, 77 MB). Varsayılan artık
"seçip kopyala" değil, **"politikaya aykırı olanı çıkar, gerisini kopyala"**. Sıfırdan yazmak
yalnızca kaynakta karşılığı olmayan yerlerde (PIN, bütçe, allowlist, kapı) doğru cevaptır.

Lisans konusu bu kararı **engellemiyor**: Flow GPL-3, eytb GPL-3 — birleştirme uyumlu.
Bu yüzden "lisansı şimdilik boş ver" demeye gerek yok; başlık ve `ATTRIBUTION.md` kaydı
maliyetsiz olduğu için korunur.

### Kopyalama filtresi

| Akıbet | Flow özelliği |
|---|---|
**Kopyala** | kanal ekranı · geçmiş · kaldığı yerden devam · oynatma listeleri · arama **UI'ı** · altyazı/kalite/hız ayarları · görünüm (ızgara/karanlık/AMOLED hariç tutulabilir) · bildirimler · kuyruk · uyku zamanlayıcısı · ekolayzır |
**Uyarla** | arama (tüm YouTube yerine **allowlist içi**) · öneriler (yalnız izinli kanallardan) · shorts (kapıdan geçen) |
**Kopyalama** | hesap/senkron, co-watch, sosyal/paylaşım, "YouTube'da aç", kapıyı atlayan doğrudan oynatma yolları, DeArrow/SponsorBlock dış servisleri |

Karar ölçütü tek: **bir özellik, izin verilmeyen bir videoya giden yeni bir yol açıyor mu?**
Açıyorsa kopyalanmaz; açmıyorsa kopyalanır.

## "Mantıklıysa"nın ölçülebilir hâli

Belirsiz bir "uygunsa kopyala" kuralı pratikte "hiç kopyalama"ya dönüşür — çünkü sıfırdan yazmak
daha tanıdık. Bu yüzden kural bir **çıktı** istiyor: her uygulama raporunda

> baktığım istemciler: Flow `<yol>`, LibreTube `<yol>` → **kopyaladım / karşılığı yok / uymuyor**, çünkü …

cümlesi yoksa iş **eksik** sayılır. Kontrol edilebilir tek şey bu: iddia değil, kaynak adı.
Ticket şablonlarına bu kural yazıldı (`.scratch/eytb-v1/issues/*.md`).

## Fork değil, vendoring

Kopyalama ilişkisi netleştirildi: eytb Flow'un **forku değil**. Belirli dosyalar **sabit bir
commit'ten** (`1ee128f`) kopyalanır, bizim arayüzlerimize uyarlanır, **upstream ile birleştirilmez**.
Fork olsaydı upstream commit'lerini birleştirirdik ve onların mimarisini/veri katmanını miras alırdık.

Ölçüm (2026-12-13): bizim kod 25.279 satır, kopya 2.492 (**%8**); oynatıcı kopyası planlandığında ~%24.

İlişki şu iki durumda **fork** olarak yeniden adlandırılır: (1) kopya payı %50'yi aşarsa,
(2) Flow'un veri katmanı (ViewModel/Hilt/repository) ithal edilirse. O noktadan sonra upstream
sürüm takibi, güvenlik yamaları ve geri katkı zorunlu hâle gelir.

Süreç, pin ve upgrade politikası: `docs/VENDORED.md` · envanter: `tools/vendored.sh`.

## Kuralın keskin hâli: "dosyayı al, içini sil"

Ürün sahibi haklı bir soru sordu: *"neden her şeyi kopyalayıp yalnız kullanım senaryomuzu bozan
özellikleri silmiyorsun?"* Cevap, kuralın **hangi tanelikte** uygulandığında saklı:

| Tane | Davranış |
|---|---|
**Dosya** | **Kopyala.** Flow'un dosyası alınır, içindeki kullanmadığımız satırlar silinir |
**Veri katmanı** | **Kopyalama.** Flow'un ViewModel/Hilt/Room/API'sine bağlı dosya, kendi başına derlenmez; onun yerine **saf UI parçası** alınır, dikiş yeniden yazılır |

Ölçüm: oynatıcı ağacı Flow'da **241 dosya / ~37.000 satır**. Biz **~4.000 satır** kopyaladık ve bu,
istediğimiz *tüm* sunumsal kısım. Kalan ~33.000 satır: canlı sohbet tekrarı, canlı sayılar, notlar,
beğenmeme, ambient, uyandırma, engagement, audio card, ekolayzır, mini oynatıcı, cast, DeArrow,
SponsorBlock, küresel video. Yani "hepsini kopyala" fiilen **o 33.000 satırın bağımlılıklarını da
ithal etmek** demek — Flow'un mimarisini, yani sonunda fork olmayı.

Somut kanıt (dosya taneliği gerçekten uygulandı): `MediaDownloadSheet` **440 → 166 satır**
(kalite kataloğu, kodek, ses parçası, altyazı, klasör seçici, WiFi kuralı silindi), `PlayerSettings`
5 dosya olduğu gibi alındı, `VideoQuickActionsSheet` 415 → 197.

**Tek istisna ile dürüstlük:** `MediaDownloadSheetCompact` (344 satır) **tamamen** atıldı, çünkü
alanlarının *hiçbiri* bizim modelimizde yoktu; kopyalansaydı boş bir form olurdu. Kural "her dosyayı
kopyala" değil, "kopyalanabilir her dosyayı kopyala".
