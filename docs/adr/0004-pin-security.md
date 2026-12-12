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
