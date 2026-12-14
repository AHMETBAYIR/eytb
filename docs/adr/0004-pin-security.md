# PIN güvenliği: PBKDF2-HMAC-SHA256, düz SharedPreferences, 6 hane

PIN doğrulaması `javax.crypto`'nun **PBKDF2-HMAC-SHA256**'sı ile yapılır (600.000 iterasyon, 16 bayt `SecureRandom` tuzu, 32 bayt çıktı); kayıt düz uygulama-özel `SharedPreferences`'ta tutulur; PIN **6 hanedir**.

Spec'teki üç varsayım araştırmayla çürüdü ve bu ADR onları değiştiriyor:

1. **bcrypt yerine PBKDF2.** bcrypt ek bir bağımlılık getiriyor ve bizim ölçümümüzde 12 cost ile 256 ms harcıyor (eski cihazda 438 ms). PBKDF2 600k iterasyonla 71 ms ve **sıfır bağımlılık**; `PBKDF2withHmacSHA256` zaten API 26+ ile listeli, yani `minSdk`'ımızın tam sınırında.
2. **"Keystore destekli şifreli tercihler" yerine düz tercihler.** `androidx.security-crypto`'nun `EncryptedSharedPreferences`'ı 1.1.0'da **deprecated** (Temmuz 2025, "bunun yerine `android.content.SharedPreferences` kullan"). Ayrıca bir *hash* sır değildir: şifreleme burada at-rest koruma sağlar, çalışan bir cihazda hiçbir şey kazandırmaz. Kazanç yanılsaması yaratmak, gerçek korumayı gizlemekten kötüdür.
3. **4 hane yerine 6 hane.** 4 haneli PIN 10.000 olasılık demek. Desteklenebilir her KDF maliyetinde (açılışın yarım saniyenin altında kalması şartıyla) tüm uzay eldeki hash üzerinde bir saatten kısa sürede denenir. `minSdk`'ımızın tam sınırında. **Yani KDF seçimi burada kozmetiktir; asıl kaldıraç hane sayısı, kalıcı deneme merdiveni ve yeniden kilitlenme süresidir.**

## Considered Options

- **bcrypt-12** (spec'in ilk tercihi, `at.favre.lib:bcrypt`): yeni bağımlılık, 3-6× daha yavaş açılış; 10.000 olasılık karşısında PBKDF2'den anlamlı ölçüde daha iyi değil.
- **Argon2**: Android'de standart JCA sağlayıcısı yok; bağımlılık veya native kod gerektirir. Bu ürün için orantısız.
- **`EncryptedSharedPreferences`**: deprecated, ve bir hash'i şifrelemek tehdit modelini değiştirmiyor.
- **4 haneli PIN**: hızlı giriş, ama arama uzayını 100× küçültür. Reddedildi.

## Consequences

- **PIN, ayarları korumaz.** "Uygulama verisini temizle" PIN'i, allowlist'i ve bütçeyi siler; çocuk sonra kendi PIN'ini kurar. **İçerik kapısı, uygulamayı kullanan çocuğa karşı korur; Ayarlar'a erişebilen çocuğa karşı korumaz.** Bu sınır ürün metninde açıkça yazılmalı — yanlış güven vermek, korumamaktan kötüdür.
- `allowBackup="false"` zorunlu: yedekten geri yükleme, PIN'i ve allowlist'i geri getirmemeli.
- Kayıt okunamazsa uygulama **kilitli kalır** (fail-closed); kurtarma yolu "veriyi temizle"dir.
- Kayıt biçimi algoritmayı taşır (`pbkdf2-sha256$v1$it=…$salt$hash`), böylece ileride parametre değişse bile eski kayıtlar doğrulanabilir.
- Deneme sayacı **doğrulamadan önce** artırılır ve kalıcıdır; süreç öldürülerek ücretsiz deneme kazanılamaz.

## PIN değiştirme (ticket 41)

Depo (`ParentStore.savePin`) hazırdı, **ekran yoktu**: değiştirilemeyen bir PIN kilit değil,
kutusuna basılmış şifredir. Akış tek ekranda (mevcut → yeni → yeni tekrar) ve şu kurallarla:

- **Zayıf PIN reddedilir; kural tek yerde** (`:auth/PinRules`): 6 hane, tekrar eden (`111111`),
  sıralı (`123456`/`654321`). İlk kurulum da (`PinSetup`) PIN değiştirme de (`PinChange`) aynı
  fonksiyonu çağırır — iki kopya, iki farklı cevap demek olurdu. Cümle `:app`'te
  (`pinRuleText`): gerekçe `:auth`'tan, metin arayüzden.
- **Başarıda deneme merdiveni sıfırlanır** (`failed_count = 0`, `locked_until = null`): yeni PIN,
  eski PIN'in hatalarını **miras almaz**. Aksi hâlde "PIN'imi değiştirdim" diyen ebeveyn bir
  sonraki açılışta kendini kilitli bulurdu.
- **Mevcut PIN, deneme merdiveninden geçerek** doğrulanır: sayaç doğrulamadan **önce** yazılır
  (aynı `increment-then-verify`); yanlışsa kayıt değişmez, sayaç artar.
- **Kilitliyken değiştirme kapalı**: merdiven dolmuşsa doğrulanacak bir "mevcut PIN" yoktur;
  kilidi açan bir yol kilidi anlamsız kılardı.
- **Başarıdan sonra ebeveyn oturumu kapanır** (`ParentSession.lock()`): PIN'i az önce yazmış
  olmak, ebeveyn modunu açık bırakmanın gerekçesi değil; `RelockPolicy` bundan sonra normal işler.
- **Olay yazılır, değer yazılmaz**: `pin_events` halkasında `Instant|PIN değiştirildi` (son 10
  satır, `ParentStore`). İçerik kapısının **denetim kaydına** (`eytb_audit.db`) yazılmıyor: o
  tablo bir **ret** satırı — video, kanal ve gerekçe taşıyor. PIN değişiminin videosu yok; sahte
  bir video kimliği yazmak "hangi video reddedildi" sorusunu bozardı (GLOSSARY: *Denetim kaydı*).

Yan sonuç, açıkça yazılıyor: cihazın bilinen test PIN'i `111111` bu kurala takılır, yani ürün
yolu onu **hiçbir zaman** yazmaz. Test/kurulum fikstürü (`app/src/debug` `op pin`) kaydı doğrudan
yazar; ürün kodunda kuralı atlayan bir API yoktur.
