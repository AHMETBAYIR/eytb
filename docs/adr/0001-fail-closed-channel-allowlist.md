# Fail-closed kanal allowlist tek içerik kapısıdır

Bir video **yalnızca ve yalnızca** yayıncı kanalı allowlist'te ise oynatılabilir. Kontrol liste render'ında değil, **stream çözümleme anında** yapılır: allowlist dışı bir video için oynatılabilir URL hiç üretilmez. Varsayılan ret; "allowlist = muafiyet" yorumu yok.

## Considered Options

- **Listeyi UI'da filtrele** (WizeStream'in `ContentBlockingHelper` yaklaşımı). Daha az kod, ama ilgili videolar, karışık playlist, paylaşılan link, bildirimden açılış ve indirme gibi yollardan bypass edilir. Üstelik o varyant allowlist'i *muafiyet* olarak işliyor: fail-open, yani ebeveyne yanlış yönde güven veriyor.
- **Android seviyesinde engelle** (erişilebilirlik servisi / Device Owner). "Şu kanal" kavramını ifade edemez, izin gerektirir, ve Device Owner pratikte elde edilemiyor (factory reset veya ADB).

## Consequences

- Arama, öneriler ve ilgili videolar ya kaldırılır ya allowlist'e filtrelenir. Arama için ADR-0003.
- **İndirme de aynı kapıdan geçer.** Çevrimdışı bir video, kanalı allowlist'ten çıkarıldığında oynatılamaz hale gelir; cihazda dosya bulunması bir yetki değildir. İndirilen içerik oynatılırken **günlük bütçe**'yi de tüketir, yoksa "bugün indir, yarın sınırsız izle" bir bypass olur.
- Politika saf bir fonksiyon olduğu için JVM testinde emülatörsüz doğrulanabilir.
- Yeni bir içerik yolu (indirme, bildirim, deep link, playlist) eklenirse **aynı kapıdan geçmek zorunda**. Kapıyı atlayan yol bir bug'dır, bir özellik değil.
- **İptalin dürüst sınırı.** Bu kural uygulamanın *içinde* ve kendi yüzeylerinde uygulanır. Baytlar sandbox'tan çıktığında (root, adb, debuggable build, Android 11 öncesi harici dizin) hiçbir şey onları geri alamaz; at-rest şifreleme tek gerçek mekanizmadır ve v1 için kapsam dışıdır (`docs/research/ticket-09-10-downloads.md` §6). "Geri alınabilir indirme" iddiası bu sınırla birlikte okunmalı — yanlış güven vermek, korumamaktan kötüdür. Somut örnek, geliştirme sırasında ölçüldü (2026-12-12): cihazda `adbd` TCP 5555'te açıkken shell uid'si `ext_data_rw` grubundadır ve indirilen MP4'ü `adb shell` ile doğrudan okur. Yani **ADB erişimi olan bir cihazda bu ADR'nin indirme garantisi yoktur**; garanti uygulamanın kendi yüzeylerinde geçerlidir. Dağıtım öncesi kontrol listesine "geliştirici seçenekleri ve ADB kapalı" maddesi eklenmeli.
