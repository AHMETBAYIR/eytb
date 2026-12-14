Status: ready-for-agent
Tracker: local markdown (`.scratch/eytb-v1/`)

# eytb v1 — Ebeveyn denetimli unofficial YouTube istemcisi

## Problem

Bir ebeveyn, çocuğunun tablette video izlemesini istiyor ama YouTube'un kendi uygulamasına güvenemiyor: öneriler ve arama, ebeveynin onaylamadığı içeriği çocuğun önüne çıkarıyor; izleme süresi üzerinde kontrol yok; "Kids" modu ya çok dar ya da kolayca atlanıyor. Ebeveynin istediği şey net bir sınır: **çocuk yalnızca ebeveynin onayladığı kanalları izleyebilsin, günlük bir süre sınırı olsun, ve bu sınır çocuk tarafından atlatılamasın.**

Bugün bu ihtiyacı karşılayan bir çözüm yok. Genel ebeveyn denetim uygulamaları cihazın tamamını denetlemeye çalışıyor: fazla geniş, ağır izinler, kurulumu zor. YouTube istemcileri ise ya tamamen açık ya da hiç kullanılamaz durumda.

## Kitle: 4–15 yaş

Uygulama **çocuk uygulaması değil**. Aralık 4–15: 4 yaşındaki için 4 kanal ve kısa süre,
15 yaşındaki için 20 kanal ve uzun süre — fark **profille** kurulur (ADR-0006). En üst uçtaki kullanıcı
gencin kendisi — yani
uygulamayı küçümsemeden, normal bir istemci gibi kullanacak biri. Kısıtlar **görünümde
değil, politikada**: allowlist, günlük bütçe, program penceresi. Bu yüzden "çocuk olduğu
için" hiçbir özellik kısılmaz (hız, altyazı, kalite, geçmiş, listeler, arama tam kapsamdadır);
yalnızca "politikaya aykırı olduğu için" kısılır.

## Profiller (ADR-0006)

Her çocuk bir **profil**: kendi allowlist'i, günlük süresi, program penceresi, kanal sınırları ve
geçmişi. Tek ebeveyn PIN'i profilleri yönetir; profiller arası geçiş **şifresizdir**. Tek profil
varsa seçim ekranı hiç gösterilmez. Kanal sınırı toplamdan bağımsızdır: ikisinden önce dolan durdurur.

## Navigasyon — beş sekme (sabit)

| Sekme | İçerik | Ticket |
|---|---|---|
**İzle** | Feed: tazelik şeridi, kalan süre rozeti, videolar, "tekrar izle" satırı | 07, 12, 13, 14 |
**Kanallar** | Allowlist kanalları; kanala dokun → o kanalın videoları | 19 |
**Geçmiş** | İzlenenler, "devam et"; silme **yalnız ebeveynde** (AGENTS.md, karar `1f1a63b`) | 20 |
**Listeler** | Yerel oynatma listeleri; kuyruk kapıyı atlamaz | 21 |
**Ebeveyn** | PIN, allowlist, bütçe, pencere, "bugün", görünüm | 04, 05, 15, 17, 18 |

Arama bir sekme **değil**: feed'in üstünde bir alan (ticket 06). Allowlist 5–10 kanalken
arama çoğu zaman gereksiz; her sekme hedef büyüklüğünü küçültür. Beş, YouTube'un kendi
düzeniyle aynı büyüklükte.

## Çözüm

Tek bir Android uygulaması: `eytb`. İlk açılışta ebeveyn bir PIN belirler ve **kanal allowlist**'e kanal ekler. Sonrasında uygulama **çocuk modu**'nda normal bir video istemcisi gibi çalışır — ama yalnızca allowlist'teki kanalların videolarını gösterir, yalnızca onların içinde arama yapar, ve **günlük bütçe** ile **program penceresi** sınırlarına uyar.

Sınır gerçek bir sınırdır: kanalı allowlist'te olmayan bir video **hiçbir yoldan** oynatılamaz — ilgili video, playlist, paylaşılan link, bildirim veya cihazdaki **indirme** fark etmez. İndirme bir yetki değildir; kanal allowlist'ten çıkarıldığında oynanamaz hale gelir.

## Kullanıcı hikâyeleri

### Ebeveyn: kurulum ve yönetim

1. Bir ebeveyn olarak, ilk açılışta PIN belirlemek zorunda kalmak istiyorum; böylece çocuk uygulamayı benden önce yapılandıramaz.
2. Bir ebeveyn olarak, uygulamanın boş bir **kanal allowlist** ile başlamasını istiyorum; böylece açıkça izin vermediğim hiçbir şey izlenemez.
3. Bir ebeveyn olarak, kanalı URL yapıştırarak eklemek istiyorum; böylece kanal adını harfi harfine yazmak zorunda kalmam.
4. Bir ebeveyn olarak, kanalı adla arayarak eklemek istiyorum; böylece URL'sini bilmediğim kanalları bulabilirim.
5. Bir ebeveyn olarak, yeni eklediğim kanalın hâlâ indeksleniyor olduğunu görmek istiyorum; böylece videolarının neden henüz görünmediğini anlarım.
6. Bir ebeveyn olarak, allowlist'te kanalın adını ve avatarını görmek istiyorum; böylece doğru kanalı eklediğimi teyit ederim.
7. Bir ebeveyn olarak, kanalı allowlist'ten çıkarmak istiyorum; böylece videoları izlenemez hale gelir.
8. Bir ebeveyn olarak, kanalı çıkardığımda **indirme**'lerinin de oynanamaz hale gelmesini istiyorum; böylece geri alınmış bir izin dosya olarak yaşamaya devam etmez.
9. Bir ebeveyn olarak, dakika cinsinden bir **günlük bütçe** belirlemek istiyorum; böylece toplam ekran süresi sınırlanır.
10. Bir ebeveyn olarak, haftanın her günü için **program penceresi** tanımlamak istiyorum; böylece izleme anlaşılan saatlerle sınırlanır.
11. Bir ebeveyn olarak, PIN'i değiştirmek istiyorum; böylece çocuğun görmüş olabileceği bir kimlik bilgisini yenileyebilirim.
12. Bir ebeveyn olarak, uygulama bir süre arka planda kaldıktan sonra PIN'in yeniden sorulmasını istiyorum; böylece açık bırakılmış uygulamayı eline alan çocuk **ebeveyn modu**'na ulaşamaz.
13. Bir ebeveyn olarak, PIN denemelerine sınır ve bekleme süresi istiyorum; böylece tahmin pratikte işe yaramaz.
14. Bir ebeveyn olarak, bugün kalan bütçeyi tek bakışta görmek istiyorum; böylece uzatıp uzatmayacağıma karar veririm.

### Çocuk: izleme

15. Bir çocuk olarak, izin verilen kanalların son videolarından bir akış görmek istiyorum; böylece arama yapmadan bir şey seçebilirim.
16. Bir çocuk olarak, yalnızca izin verilen kanalların içinde arama yapmak istiyorum; böylece aradığımı bulurum ama başka bir şey görmeden.
17. Bir çocuk olarak, videoyu tanıdık ve normal bir oynatıcıda oynatmak istiyorum; böylece uygulama bir ceza gibi hissettirmez.
18. Bir çocuk olarak, başka uygulamaya geçtiğimde sesin devam etmesini ve bildirimde görünmesini istiyorum; böylece dinlemeye devam edebilirim.
19. Bir çocuk olarak, videoya kaldığım yerden devam etmek istiyorum; böylece yerimi kaybetmem.
20. Bir çocuk olarak ve izin verilen içerikten oluşan izleme geçmişimi görmek istiyorum; böylece daha önce izlediğimi bulabilirim.
21. Bir çocuk olarak, süre sınırına yaklaşırken kalan süreyi görmek istiyorum; böylece uygulamanın durması sürpriz olmaz.
22. Bir çocuk olarak, bütçe bittiğinde azarlamayan net bir mesaj görmek istiyorum; böylece neden durduğunu ve ne zaman devam edeceğini bilirim.
23. Bir çocuk olarak, program penceresi dışında olduğumda net bir mesaj görmek istiyorum; böylece ne zaman izleyebileceğimi bilirim.
24. Bir çocuk olarak, indirilmiş videoları ağ olmadan izlemek istiyorum; böylece yolculuk boşa gitmez.
25. Bir çocuk olarak, bir videoyu tek dokunuşla indirip ilerlemesini görmek istiyorum; böylece çevrimdışına çıkmadan hazırlanabilirim.
26. Bir çocuk olarak, indirilmiş bir videoyu silmek istiyorum; böylece tablet dolmaz.
27. Bir çocuk olarak, ilgili videoların yalnızca izin verilen kanallardan çıkmasını istiyorum; böylece öneri zinciri allowlist'in dışına hiç çıkmaz.
28. Bir çocuk olarak, izin verilmeyen öğeler içeren bir playlist'te yalnızca izin verilen öğeleri görmek istiyorum; böylece tek bir kötü öğe gerisini gizlemez.

### Sınırın kendisi (fail-closed davranış)

29. Bir ebeveyn olarak, allowlist dışı bir videoyu deep link ile açma denemesinin başarısız olmasını istiyorum; böylece paylaşılan link bir bypass değildir.
30. Bir ebeveyn olarak, allowlist dışı bir videoyu bildirimden açma denemesinin başarısız olmasını istiyorum; böylece bildirim yüzeyi bir bypass değildir.
31. Bir ebeveyn olarak, allowlist'ten çıkarılan kanalın **indirme**'lerinin anında oynanamaz olmasını istiyorum; böylece izni geri almak anında etki eder.
32. Bir ebeveyn olarak, uygulama karar veremediğinde (ağ hatası, çıkarma hatası, bozuk indeks) oynatmayı reddetmesini istiyorum; böylece belirsizlik hiçbir zaman çocuğun lehine çözülmez.
33. Bir ebeveyn olarak, **indirme**'den izlemenin de **günlük bütçe**'yi tüketmesini istiyorum; böylece "bugün indir, yarın sınırsız izle" bir açık değildir.
34. Bir ebeveyn olarak, bütçenin gece yarısından değil **program penceresi**'nin açılışından sayılmasını istiyorum; böylece akşam geç saatte izlemek sessizce bedava olmaz.
35. Bir ebeveyn olarak, cihaz saatini değiştirmenin bütçeyi geri vermemesini istiyorum; böylece bir sistem ayarı hile olmaz.
36. Bir ebeveyn olarak, engellenen bir denemenin yerel bir denetim kaydı bırakmasını istiyorum; böylece ne denendiğini görebilirim.

### Bakım ve güven

37. Bir geliştirici olarak, bilinen bir video üzerinde günlük otomatik çıkarma kontrolü istiyorum; böylece upstream kırılmasını kullanıcılar bildirmeden önce görürüm.
38. Bir geliştirici olarak, extractor bağımlılığını tek satırda yükseltebilmek istiyorum; böylece upstream düzeltmesi uygulama koduna dokunmadan gelir.
39. Bir geliştirici olarak, uygulamanın hiç analytics, çökme raporlama veya hesap içermemesini istiyorum; böylece gizlilik iddiası yapısal olarak doğru olur.
40. Bir geliştirici olarak, kaynağın GPL-3.0 (tam olarak v3) altında yayınlanmasını istiyorum; böylece dağıtım uyumlu olur ve fork upstream'e dönebilir.

## Uygulama kararları

- **Platform**: Android, Kotlin, Jetpack Compose + Material3. `minSdk 26`, `compileSdk 36`, `targetSdk 36` — en yakın iki analog istemcinin (LibreTube, Flow) hâlihazırda kullandığı eşik.
- **Build şekli**: mevcut bir istemcinin fork'u değil, **sürümlenmiş extractor bağımlılığı** üzerine ince uygulama (ADR-0002). Extractor upstream release olarak tüketilir; extraction düzeltmeleri **yalnızca** bağımlılık yükseltmesiyle gelir, kod kopyalayarak değil.
- **Yeniden kullanılan kod** (GPL-3.0, atıfla): LibreTube'un `MediaServiceRepository` arayüzü (55 satır) ve extractor→model eşleme implementasyonu (520 satır). XML layout'ları, Fragment'ları ve navigasyonu **kullanılmaz**.
- **İçerik kapısı bir filtre değil, decorator'dır** (ADR-0001): her içerik okuması tek bir Kotlin arayüzünden geçer ve politika, extractor'a dayanan implementasyonun **üstünde** bir decorator'dır — yani extractor'a yalnızca kapıdan ulaşılır. İkinci bir stream çözümleme yolu olmamalı; decorator dışında doğrudan extractor çağrısı bir kusurdur.
- **`PolicyEngine`** (saf, Android'siz): bir **kanal allowlist**, bir **program penceresi**, bir bütçe defteri ve bir **güvenilir saat** verildiğinde, bir video için izin/ret kararı verir ve gerekçesini bildirir. Varsayılan ret: çözülemeyen her girdi reddeder.
- **`TrustedClock`**: açılıştan bu yana monoton zaman, kalıcı bir duvar saati referansına çıpalanır; ileri veya geri sıçrama kaydedilir ve bütçeyi geri vermez. Bütçe muhasebesi gece yarısına değil **program penceresi**'nin açılışına çıpalanır.
- **Arama yerel indekste** (ADR-0003): YouTube'un `search` endpoint'ine çağrı yok. Kanalların uploads akışı geriye dönük doldurulur ve yerel olarak indekslenir; arama kutusu yalnızca bu indeksi sorgular.
- **İndirme**: Media3 `DownloadManager` + foreground service (`dataSync` tipi) + uygulamaya özel harici depolama (depolama izni gerekmez). DASH akışlarında ses ve video ayrı geldiği için bir birleştirme adımı zorunlu; önce Media3 Transformer, olmazsa NewPipe'ın `Mp4FromDashWriter`'ı.
- **PO token**: bu extractor sürümünde (`v0.27.1`) **gerekmiyor** — akışlar `VISIONOS` istemcisinden geliyor ve URL'lerde `pot=` yok (spike, 2026-12-12, `docs/research/extractor-spike.md`). Bu yüzden v1'de WebView/BotGuard yolu **yok**; `PoTokenProvider` seam'i yalnızca ileride gerekirse diye açık kalıyor. Kırılma alarmı: extractor yükseltmesinden sonra bu seam'in hâlâ no-op olduğunu doğrula.
- **PIN**: **6 hane** (ADR-0004). PBKDF2-HMAC-SHA256, 600.000 iterasyon, 16 bayt rastgele tuz; kayıt biçimi algoritmayı ve iterasyonu taşır ki parametre değişse bile eski kayıt doğrulanabilsin. Düz uygulama-özel tercihlerde saklanır — `EncryptedSharedPreferences` deprecated ve bir *hash* sır değildir. Denemeler kalıcı sayaçla sınırlı (5 ücretsiz, sonra 30s→30dk merdiven); sayaç **doğrulamadan önce** yazılır ki süreç öldürmek ücretsiz deneme kazandırmasın. Kurtarma yolu yok.
- **Gizlilik duruşu**: hesap yok, giriş yok, analytics yok, çökme raporlama yok, reklam yok. Tüm durum cihazda.
- **Dağıtım**: GPL-3.0 (tam olarak v3; sonraki sürümlere geçiş klozu yok — ADR-0005), imzalı APK. F-Droid artık zorunlu değil: APK'lar doğrudan GitHub Releases'ten çıkar, F-Droid'e girmek *istenirse* yapılır. YouTube'dan içerik çeken hiçbir istemci Play Store'da yayınlanamadığı için Play hedef değil.

## Kod kopyalama (ADR-0005)

UI ve ek özellikler **kopyalanarak** alınır; sıfırdan yazmak yalnızca kaynakta karşılığı
olmayan yerlerde (PIN, bütçe, allowlist, kapı) doğru cevaptır. Kaynak depo
`references/flow` (klonlu, commit `1ee128f`). Lisans uyumlu: Flow GPL-3, eytb GPL-3.

Tek filtre: **bir özellik, izin verilmeyen bir videoya giden yeni bir yol açıyor mu?**
Açıyorsa kopyalanmaz, açmıyorsa kopyalanır.

## Test kararları

**İyi test nedir**: davranışı public arayüzden doğrulayan, implementasyon detayına dokunmayan test. Test, sınıfı değil **değişmezi** adlandırır. Merkezî değişmez tek cümle: *kanalı allowlist'te olmayan bir video asla oynatılamaz* — ve bu, emülatör olmadan kanıtlanabilmelidir.

**Seam'ler, en yüksekten başlayarak (az olması iyidir):**

1. **`PolicyEngine`** — saf Kotlin, Android tipi yok, sahte saat ve sahte defter enjekte edilir. Birincil seam budur ve test yükünün çoğunu taşımalı: allowlist üyeliği, program penceresi sınırları, bütçe tükenmesi, saat sıçramasına dayanıklılık ve "belirsizlikte ret" kuralı. Test adlarında domain sözlüğü kullanılır.
2. **Kapılı içerik arayüzü (extractor'a dayanan repository üzerindeki decorator)** — çağrıları kaydeden sahte bir delegate ile test edilir. Her giriş noktası için bir test: allowlist dışı video delegate'e **hiç ulaşmaz**, ve delegate hatası izin değil ret olarak yüzeye çıkar.
3. **Yerel arama indeksi** — indeksleme, geriye dönük doldurma, kanal çıkarma ve "indekslendi ama boş" durumu, bellek içi veritabanına karşı.

Compose UI v1'de bilinçli olarak **seam değildir**: elle ve ekran görüntüsüyle doğrulanır, iddiayla değil. Gerçek oynatma süresi üzerinden bütçe muhasebesi, medya hattını simüle ederek değil, oynatıcı servisi ile defter arasındaki sınırda bir kez doğrulanır.

Bu repoda önceki örnek yok — proje sıfırdan. En yakın referans, araştırma notlarının politika katmanını saf fonksiyon tutma önerisi: tam da Android'siz test edilebilir kalsın diye.

## Kapsam dışı

- **Shorts** — dikey sonsuz kaydırma akışı yok; allowlist'teki kısa videolar normal feed'de görünür.
- ~~Canlı yayınlar~~ → **artık destekleniyor** (ticket 37, ürün kararı). Canlıda seek/hız/indirme
  yoktur; bütçe aynı işler.

- **Escape guard**: cihazdaki resmî YouTube uygulamasını engelleme veya gizleme. Erişilebilirlik ya da device-owner yetkisi gerektiriyor ve v1 için açıkça reddedildi.
- Çoklu çocuk profili, çocuk başına bütçe veya allowlist. (**Abonelik grupları** v1 sonrası: allowlist küçükken anlamlı değil.)
- PIN kurtarma, uygulama içi PIN sıfırlama, hesapla kurtarma.
- Yorumlar, canlı sohbet, trending ve allowlist dışına taşan abonelik akışı.
- Google hesabıyla giriş, YouTube aboneliklerini senkronize etme.
- SponsorBlock, DeArrow, sadece-ses modu. (**Oynatma hızı artık kapsam İÇİ** — ticket 16.)
- Chromecast, çoklu kullanıcılı tablet, Wear, iOS. (**Android TV artık kapsam İÇİ** — ADR-0011.)
- Play Store dağıtımı.
- Sunucu bileşeni: eytb yalnızca yerel çalışan bir istemcidir.

## Kabul edilen v1 kapsamı

Ürün sahibi ek özellikleri onayladı; hepsi ticket'laştırıldı:

| Ticket | Özellik | Neyin yerine |
|---|---|---|
12 | Geçmiş + kaldığı yerden devam + **"Tekrar izle"** | autoplay |
13 | **Tazelik şeridi** + "Yeni videolar" | trending |
14 | **Kalan süre rozeti** + duruş/kilit ekranı | sonsuz kaydırma dürtüsü |
16 | **Oynatma hızı**, altyazı varsayılanı, ekranı açık tut | — |
17 | Karanlık mod, liste/ızgara, veri tasarrufu, thumbnail kalitesi | — |
15 | **Kanal listesi içe aktarma** | onboarding sürtünmesi |
18 | Denetim kaydı + veli özeti (kanal bazında) | — |

Filtrelenmiş ilgili videolar zaten kapıda çalışıyor (`GatedContentSource.related`).

Yoğunluk kuralı: **normal istemci yoğunluğu** — çocuk için büyütülmüş dokunma hedefi veya
dev metin **yok** (ürün sahibi kararı). İki satır başlık korunur.

## Notlar

**Baskın risk upstream kırılması, bizim kodumuz değil.** YouTube'un InnerTube yüzeyi değişiyor ve çıkarma bozuluyor (PO token, SABR, 403 dalgaları). Projenin sağlığı bu yüzden bir özellik kümesine değil bir **bakım ritmine** bağlı: bilinen bir videoyu çözen günlük canary, tek satırlık extractor yükseltmesi, hızlı release. Bu ritim v1'den sonra değil, ilk kilometre taşında kurulmalı.

**Hukuki duruş.** Yetkisiz istemcilerin takip edilen bir kaldırılma geçmişi var ve resmî Data API bu ürünün ihtiyaç duyduğu özellikleri (arka planda çalma, çevrimdışı kopya, oynatıcı değişikliği) yasaklıyor. Extractor GPL-3.0 gerektirdiği için lisans GPL-3.0 (tam olarak v3; ADR-0005); kaynak yayınlanır.

**PIN'in gerçekten koruduğu şey.** "Uygulama verisini temizle" PIN'i, **kanal allowlist**'i ve **günlük bütçe**'yi sıfırlar; çocuk sonra kendi PIN'ini kurar. **İçerik kapısı, uygulamayı kullanan çocuğa karşı korur; Ayarlar'a erişebilen çocuğa karşı korumaz.** Bu sınır ürün metninde açıkça yazılmalı — yanlış güven vermek, korumamaktan kötüdür (ADR-0004).

**Açıkça reddedilen alternatifler** üç ADR'de: `docs/adr/0001`, `0002`, `0003`. İçerik kapısının etrafından dolaşan bir kısayol önermeden önce onları okuyun — neden reddedildikleri orada yazıyor.
