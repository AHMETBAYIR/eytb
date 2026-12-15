# Güvenilir saatin doğrulanması ve saat dilimi

**İlgili:** ticket 78, 79 · `docs/research/ticket-08-budget-accounting.md`

## Bağlam

Güvenilir saat bugün boot içinde `SystemClock.elapsedRealtime()` ile ilerliyor; yeniden
başlatmayı duvar saatinden köprüleyerek geçiyor ve asla geri gitmiyor (geri gitme hatası
`0e24f1f` ile düzeltildi). Köprü **duvar saatine güvendiği için** açık bir delik kalıyor:
uygulama gözlemleyemeden saat ileri alınır ve cihaz yeniden başlatılırsa yeni bir günlük
bütçe/pencere açılabiliyor (`docs/research/ticket-08-budget-accounting.md` §4.1).

İkinci sorun saat dilimi: program penceresi bugün `ZoneId.systemDefault()` ile hesaplanıyor.
Android ayarlarından saat dilimi değiştirilince pencere kayıyor; bu bir pencere/bütçe kaçışı.

Uygulama zaten YouTube'a HTTPS istekleri yapıyor; her yanıtın `Date` başlığı gerçek zamanı
taşır. Yeni bir ağ isteği ya da yeni bir veri toplama gerekmiyor.

## Karar

### (a) Saat dilimi cihaz düzeyinde sabitlenir

- Tek bir **cihaz düzeyi** saat dilimi ayarı vardır; bütün profiller aynı dilimi paylaşır.
- Varsayılanı, PIN kurulumundaki cihaz saat dilimidir.
- Değiştirmek **PIN** ister (ebeveyn modu); çocuk modunda değiştirilemez.
- **Program penceresi** bu sabitlenmiş dilimde hesaplanır; Android saat dilimi değişikliği
  pencereyi veya bütçeyi kaydırmaz.
- Ayrıntı ticket 78'de. Dilim değişirken mevcut döngü sayacının nasıl işleneceği uygulama
  detayı ticket'ta.

### (b) Güvenilir saatin üst sınırı sunucu zamanıdır

- Mevcut HTTPS yanıtlarının `Date` başlığı sunucu zamanı olarak okunur; güvenilir saat bu
  değeri **geçemez**.
- **Yeni ağ isteği yok, yeni veri toplama yok.** Yalnız zaten yapılan isteklerin yanıt başlığı
  kullanılır.
- Bu üst sınır, yeniden başlatma köprüsünün duvar saatine güvenmesinden doğan
  "yeniden başlat + saati ileri al → yeni gün" açığını kapatır.
- Sert kurallar: doğrulama/ayar **tüketilmiş süreyi asla iade etmez**; güvenilir saat
  **asla sunucu zamanının ötesine taşınmaz**.

### (c) Çevrimdışı kural: yeni gün yalnız doğrulanmış zamanla açılır

- **Yeni bir gün ancak doğrulanmış zamanla açılır.** Bir yanıt saati doğrulayana kadar
  günlük bütçe **yenilenmez** ve program penceresi **son doğrulanmış güne** göre değerlendirilir.
- Çevrimiçiyken doğrulama saniyeler içinde düzelir.
- Bilinçli bedel: çevrimdışı bir cihazda gün dönümü kendiliğinden açılmaz.

### (d) Çevrimdışı evler için PIN vanası

- **"Saati doğrulanmış say"** adlı PIN korumalı ebeveyn eylemi vardır.
- Yalnız zaman **doğrulanmamışken** görünür.
- Kullanımı **denetim kaydına** yazılır.

## Açık uygulama detayları (ticket 79)

- `Date` başlığının saniye çözünürlüğü ve ağ gecikmesi için tolerans ne olacak?
- Başlığı hangi bileşen gözlemleyecek (mevcut HTTP katmanı mı, uygulama bağlantısı mı)?
- Defterle etkileşim: doğrulama ve saat ayarı çıpaya/döngüye nasıl yansıyacak? (Sınırlar
  yukarıda: tüketilmiş süre iade edilmez, güvenilir saat sunucu zamanını geçmez.)
- Zaman doğrulanmamışken çocuk ve ebeveyn ne görür?
- Vana hangi anı "doğrulanmış" sayar? Denetim kaydı satırının biçimi ne?
- "Son doğrulanmış gün" yeniden başlatma ve süreç ölümünde nasıl korunur?

## Consequences

- `ZoneId.systemDefault()` politika dilimi olmaktan çıkar; tek sabit cihaz ayarı kullanılır.
- Android saat dilimi değişikliği pencereyi kaydırmaz; seyahatte dilim değişikliği PIN ister.
- "Yeniden başlat + saati ileri al" yolu yeni gün açmaz; çevrimdışıyken gün dönümü vanaya
  bağlıdır, çevrimiçiyken saniyeler içinde düzelir.
- Yeni bir ağ isteği, yeni bir izin ya da yeni bir veri toplama yoktur.
- Saat işi (ticket 78–79), çocuk cihazı kurulumundan önceki engellerin 4. maddesidir
  (ADR-0014).
