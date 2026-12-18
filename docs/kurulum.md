# eytb kurulum rehberi

eytb, izin verdiğin kanallar dışındaki videoları oynatmayan ebeveyn denetimli bir YouTube
istemcisidir. Bu sayfa, cihazı sıfırdan kurmak isteyen bir aile için tek sayfalık rehberdir.
Alt çubukta beş sekme vardır: **İzle · Kanallar · Geçmiş · Listeler · Ebeveyn**. Ayarlar
**Ebeveyn** sekmesindedir ve PIN ile korunur.

## 1. APK'yı kur

1. [https://github.com/AHMETBAYIR/eytb/releases](https://github.com/AHMETBAYIR/eytb/releases)
   adresini aç ve en yeni **imzalı** APK'yı (`eytb-…apk`) indir. Sürüm sayfasında
   `SHA256SUMS` da vardır; istersen dosyayı doğrulayabilirsin.
2. İndirilen APK'yı aç. Android "Bilinmeyen kaynaklar" izni isterse, dosyayı açtığın
   uygulamaya (tarayıcı ya da dosya yöneticisi) izin ver: **Ayarlar → Uygulamalar → Özel
   erişim → Bilinmeyen uygulamaları yükle** (cihazına göre ad değişir) → ilgili uygulama
   için izni aç → kuruluma dön.
3. **Kur**'a bas ve uygulamayı aç.

## 2. İlk açılış ve PIN

1. İlk açılışta iki ekranlık tanıtım çıkar: **Başla** ile ilerle ya da **Atla** ile geç.
2. **Ebeveyn PIN'i belirle (6 hane)** ekranında 6 haneli bir PIN gir → **Devam** →
   **PIN'i tekrar gir** → **PIN'i kaydet**. İki giriş aynı olmalıdır; zayıf PIN reddedilir
   ("Bu PIN zayıf: …").
3. Kurulumdan sonra uygulama **Ebeveyn** sekmesini açar ve az önce belirlediğin PIN'i bir
   kez daha ister ("6 haneli PIN'i gir." → **Giriş**). Ebeveyn modu açıkken üstteki
   **Kilitle** düğmesiyle kilitlenir.
4. PIN'i unutursan: kapı ekranında **PIN'i unuttum**'a bas; açılan **Tüm veriyi sıfırla**
   ekranındaki **Silinecekler** listesini gör → **Devam** → **Yazılı onay** alanına büyük
   harflerle `SIFIRLA` yaz → **Veriyi sıfırla**. Bu yol **her şeyi** siler (PIN, kanallar,
   süre, geçmiş, listeler, indirmeler) ve uygulamayı ilk kuruluma döndürür.
5. PIN'i değiştirmek için: **Ebeveyn** → **Güvenlik** → **PIN değiştir** (mevcut PIN
   gerekir; değişimden sonra ebeveyn modu kapanır ve yeni PIN ile yeniden girilir).

## 3. Kanal ekle (izin listesi)

1. **Ebeveyn** ekranındaki **Kanallar** kartı izinli kanalları gösterir. Liste boşsa çocuk
   modunda hiçbir video görünmez.
2. **Kanal ekle** kartına `@handle`, kanal URL'si ya da kanal adı yaz. **Bul ve ekle**'ye
   bas; adla aramak için **Adla ara**'yı kullan ve çıkan sonuçlardan **Ekle**'ye bas.
3. Listedeki bir kanalı çıkarmak için **Kaldır**'a bas. Her kanalın altındaki **tavan (dk)**
   alanı o kanaldan günde en fazla kaç dakika izlenebileceğini belirler: boş bırakmak
   "tavan yok", `0` ise "bugün hiç açılmaz" demektir. **Kaydet**'e basmayı unutma.
4. Çok kanalı birden eklemek için **Liste içe aktar** kartındaki alana JSON ya da satır
   listesi yapıştırıp **İçe aktar**'a basabilirsin.

## 4. Günlük süre ve izleme saati

1. **Günlük süre** kartındaki `dakika` alanına günlük toplam süreyi yaz (1–1440 arası) ve
   **Kaydet**'e bas. İlk kurulumda 120 dk gelir; süre her gün izleme penceresi açıldığında
   sıfırlanır.
2. **İzleme saati** kartındaki `başlangıç` ve `bitiş` alanlarına saati `SS:DD` biçiminde
   yaz (örn. `07:00` ve `22:00`) ve **Kaydet**'e bas. İlk kurulumda 07:00–22:00 gelir;
   başlangıç bitişten önce olmalıdır.
3. Pencere dışında ya da günlük süre dolduğunda uygulama kilitlenir. Bu kilit yalnızca
   uygulama içindedir; cihazı kilitlemez.

## 5. Profiller (birden fazla çocuk)

- Her çocuk için ayrı bir profil aç: **Ebeveyn** → **Profiller** kartında `yeni profil adı`
  yazıp **Ekle**'ye bas.
- Her profilin kendi kanalları, günlük süresi, izleme saati, kanal tavanları, geçmişi,
  listeleri ve indirmeleri vardır. Ayarlar **açık olan profile** yazılır; profil değiştirmek
  için üstteki ada dokun. Açılışta birden fazla profil varsa "Kim izliyor?" ekranı çıkar
  (`seçili` işaretli profil gösterilir).
- Satırdaki **Ad** profil adını değiştirir, **↑** / **↓** sırayı, **Sil** profili siler.
  Son profil silinemez; silme, kaybedilecek süre/geçmiş/liste/indirme sayısını onayla sorar.
- Profiller ortak (cihaz düzeyinde) olanlar: tek ebeveyn PIN'i, **Görünüm** ayarları (tema,
  feed düzeni, thumbnail kalitesi, veri tasarrufu, sistem renkleri, altyazı varsayılanı) ve
  **Tanılama** kayıtları.

## 6. Güncelleme

- Uygulama **kendini otomatik güncellemez** ve arka planda sürüm denetlemez.
- Ebeveyn ekranındaki **Güncellemeleri denetle** düğmesi tarayıcıda
  [https://github.com/AHMETBAYIR/eytb/releases](https://github.com/AHMETBAYIR/eytb/releases)
  sayfasını açar.
- Yeni imzalı APK'yı indirip **mevcut uygulamanın üzerine** kur. Uygulamayı **kaldırıp
  yeniden kurma**: kaldırmak PIN'i, kanal listesini, süreyi ve indirmeleri siler. Aynı
  imzayla gelen güncellemede veriler korunur.

## 7. Hata bildirimi

1. **Ebeveyn** → **Tanılama** kartına git. Kartta kayıtlı çökme özeti ya da "Kayıtlı çökme
   yok." yazar; **Dışa aktar** düğmesi yalnız kayıtlı kayıt varken etkindir.
2. **Dışa aktar**'a bas: uygulama `eytb-tanilama.txt` dosyasını üretir ve Android paylaşım
   sayfasını ("Tanılama dosyasını paylaş") açar. Paylaşım hedefini sen seçersin; dosyayı
   geliştiriciye ilet (GitHub deposunda sorun kaydı açarken ekle ya da geliştiricinin
   verdiği adrese gönder).
3. Kartta açıkça yazar: **Hiçbir şey otomatik gönderilmez.** Rapor cihazda üretilir;
   içinde **izleme geçmişi, video başlıkları veya arama terimleri yoktur** (URL'ler, video
   ve kanal kimlikleri, dosya yolları ve e-postalar maskelenir).
4. Kayıtlı tanılama verilerini silmek için aynı karttaki **Sil**'i kullan.

## 8. Ne yapmaz

- **Reklam yok**: reklam katmanı yoktur (YouTube'un oynatıcısı kullanılmaz).
- **Hesap yok, giriş yok**: YouTube ya da Telegram hesabıyla giriş yapılmaz; hesap bilgisi
  istenmez.
- **Senkron yok**: kanallar, süre, geçmiş, listeler ve indirmeler bu cihazda kalır; hiçbir
  sunucuya gönderilmez.
- **Anonim kullanım sayacı (varsayılan açık, kapatılabilir)**: Ebeveyn → Gizlilik anahtarı.
  Açıkken yalnız cihazda rastgele üretilen kurulum kimliği, uygulama sürümü ve Android API
  seviyesi günde en fazla bir kez sunucuya gider; video/kanal/geçmiş/profil/PIN/cihaz kimliği/
  reklam kimliği yoktur, sunucu IP saklamaz. Kapatınca hiçbir şey gönderilmez (ADR-0041).
- **Arka planda ses yok** (0.2.0): uygulama arka plana düşünce ya da oynatıcıdan çıkınca
  oynatma durur; arka planda oynatma düğmesi 0.2.0'da yoktur.
- **Otomatik güncelleme yok**: sürümü sen denetler, imzalı APK'yı sen kurarsın.
- **Cihaz kilidi yok**: PIN uygulamayı korur, cihazı değil; Ayarlar'dan uygulama verisi
  silinirse PIN, kanal listesi ve diğer veriler birlikte silinir.
- YouTube'un resmî uygulaması değildir.
