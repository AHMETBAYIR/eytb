# eytb

Ebeveyn denetimli unofficial YouTube istemcisi. Bu bağlam, bir ebeveynin belirlediği sınırlar içinde çocuğun video izlemesini sağlayan tek uygulamayı tanımlar — cihazın tamamını denetleyen bir ebeveyn denetim paketini değil.

## Dil

**Kanal allowlist**:
Ebeveynin izin verdiği kanallar kümesi. Bir video yalnızca yayıncı kanalı bu kümedeyse izlenebilir.
_Avoid_: beyaz liste, whitelist, izin listesi, filtre listesi

**İçerik kapısı**:
Bir videonun oynatılabilir olup olmadığına karar veren tek denetim noktası. **Kanal allowlist**'e bakar ve fail-closed davranır: karar verilemiyorsa izin vermez. Reddedilen video için oynatılabilir adres hiç üretilmez.
_Avoid_: filtre, kontrol, doğrulama, moderasyon

**Çocuk modu**:
Uygulamanın normal modu. **Kanal allowlist** içindeki feed, allowlist içi arama, oynatma ve indirme vardır.
_Avoid_: kullanıcı modu, normal mod, kısıtlı mod

**Ebeveyn modu**:
PIN ile açılan, **kanal allowlist**, **günlük bütçe** ve **program penceresi** düzenleme yetkisi veren mod.
_Avoid_: admin, yönetici modu, ayarlar

**Günlük bütçe**:
Çocuğun bir günde **uygulamada** geçirebileceği toplam süre. Uygulamanın önplanda olduğu süre ile arka planda ses çaldığı süre birleşir; video izlerken de, feed'de gezinirken de sayılır. İndirilmiş içerik de bu bütçeyi tüketir.
_Avoid_: limit, kota, süre sınırı, izleme süresi

**Kanal başına kullanım**:
Bir döngü içinde belirli bir **kanal**dan geçirilen süre. **Günlük bütçe**'nin alt kümesidir; kanal bilinmeyen süre (feed'de gezinme) yalnızca toplama yazılır, kanal dağılımına girmez.
_Avoid_: kanal istatistiği, rapor

**Bütçe penceresi**:
**Günlük bütçe**'nin sayılmaya başladığı aralık. Gece yarısından değil, o günün **program penceresi** açıldığında başlar.
_Avoid_: gün, periyot

**Program penceresi**:
Gün içinde izlemenin serbest olduğu saat aralığı.
_Avoid_: takvim, saat ayarı, schedule

**Güvenilir saat**:
Sistem saatinden bağımsız ilerleyen, saat ileri sarma hilesini etkisiz bırakan zaman kaynağı. **Günlük bütçe** ve **program penceresi** bunun üzerinden hesaplanır.
_Avoid_: sunucu saati, NTP

**İndirme**:
Çevrimdışı izlenmek üzere cihaza alınmış video kopyası. Bir yetki değildir: **içerik kapısı**'ndan geçer, dolayısıyla kanalı **kanal allowlist**'ten çıkarıldığında oynatılamaz hale gelir.
_Avoid_: kayıt, cache, kopya

**İzleme geçmişi**:
Bir **profil**in izlediği videoların kalıcı kaydı: her satır video kimliği, kanalı, başlığı, süresi ve **bırakılan yer** ile birlikte tutulur. Yalnız **kanal allowlist** içindeki videolar görünür — kanal çıkarılınca satır silinmez, görünmez olur; kanal geri eklenince geri gelir.
_Avoid_: geçmiş listesi, watch history, son izlenenler

**Tekrar izle**:
Feed'in üstündeki şerit: yarıda bırakılan videoların en son izlenenden geriye sıralanmış hâli (%3–%90 arası). **Otomatik oynatma**'nın yerine geçer: sıradaki videoyu üretmez, yalnız çocuğun kendi bıraktığı yerlere döner. Video bitirilince şeritten düşer, **izleme geçmişi**'nde kalır.
_Avoid_: autoplay, sıradaki video

**Not:** "Kaldığın yerden" bu kavramın **UI etiketi**dir (şerit başlığı); kavramın adı
**yarıda kalan**'dır. "Öneri" ise ayrı bir kavramdır (aşağıda) — buradaki yasak yalnız
otomatik sıradaki video içindir.

**Denetim kaydı**:
**İçerik kapısı**'nın reddettiği denemelerin kaydı: zaman, ret gerekçesi, video ve kanal. Kapı kararının **yan etkisidir** — kaydın yazılıp yazılmaması kararı değiştirmez. Yalnız cihazda tutulur, **profil** başına son N satırla sınırlıdır, yalnız **ebeveyn modu**'nda görünür ve veli tek düğmeyle siler. **İzleme geçmişi**'nden ayrı bir dosyadır: biri silinince diğeri değişmez.
_Avoid_: log, audit trail, olay kaydı, günlük, analytics, telemetri

## Öneri ve listeler (2026-12-13)

**Öneri**:
İzinli kanallar havuzunun **içinde**, kullanıcının izleme geçmişine göre yeni video çıkarma.
Kural: **allowlist'in dışına çıkamaz** — öneri, izin verilmeyen bir kanalın videosunu asla öne
çıkarmaz. "Keşif" (dışarıdan içerik getirme) yüzeyi **yoktur**; olsaydı izin kavramı çökerdi.
_Avoid_: keşif, discovery, kişiselleştirilmiş akış (bunlar dışarıdan içerik ima eder)

**Kanal listesi**:
Bir kanalın YouTube'daki **kendi** oynatma listesi (ör. "En çok izlenenler", "Seri: …"). Bir
**içerik** kaynağıdır ama **izin vermez**: içindeki her video, oynatma anında kanal allowlist'ine
göre süzülür. Kanal allowlist'te değilse liste de görünmez.
_Avoid_: playlist (tek başına), YouTube listesi

**Kendi listem**:
Cihazda duran, ailenin kurduğu liste (ticket 21). **Kullanıcı verisidir**, içerik değil —
silinmesi içeriği silmez. Çocuk kitaplığına **dışarıdan bir kanal listesi de** ekleyebilir; eklemek
**izin vermez** (süzme yine kanal bazında).
_Avoid_: favoriler, kaydedilenler

**Kuyruk**:
Oynatma sırası: hangi video hangi sırada. **Geçicidir** — uygulama kapanınca biter, diske yazılmaz.
Her öğe sırası geldiğinde kapıdan **yeniden** geçer; kuyruk "önceden onaylanmış" sayılmaz.
_Avoid_: çalma listesi, playlist

**Yarıda kalan**:
İzlenmesi bitmemiş video (konum ≤ sürenin %90'ı). Feed'deki şeridin **UI etiketi** "Kaldığın
yerden"dir. **İzleme geçmişi**'nin bir görünümüdür, ayrı bir kayıt değil.
_Avoid_: devam edenler, resume listesi

**Canlı yayın**:
Gerçek zamanlı akış. Oynatıcıda: seek **yok**, hız **yok**, indirme **yok**, `CANLI` rozeti.
Geriden izleniyorsa "**canlıya dön**" en güncel ana atlar.
_Avoid_: stream, yayın (tek başına)

**DVR**:
Canlı yayının **bittikten sonra** izlenebilen kaydı. **Canlı değildir**: seek ve indirme açılır,
`CANLI` rozeti kalkar. Ayrım önemli — "yayın bitti" ile "hâlâ canlı" farklı davranış üretir.

**Canlıya dön**:
Canlı yayını geriden izlerken en güncel ana atlama eylemi.

**Profil**:
**Bir çocuk.** Sınırların (allowlist, günlük bütçe, program penceresi, kanal tavanları) sahibi.
Her çocuk için bir profil; birden çok çocuk = birden çok profil. "Varsayılan" adlı profil de bir
çocuğun profilidir, özel bir "yönetici profili" yoktur — ebeveyn **PIN** ile ayrı bir moddadır.
_Avoid_: kullanıcı, hesap, child account

## Saat ve arka plan (2026-12-15)

**Saat doğrulama**:
**Güvenilir saat**'in üst sınırının sunucu zamanıyla (mevcut HTTPS yanıtlarının `Date` başlığı)
doğrulanması. Yeni bir ağ isteği veya yeni veri toplama değildir; **günlük bütçe** yeni günü
yalnız doğrulanmış zamanla açar. Çevrimdışı evlerde PIN korumalı "Saati doğrulanmış say" vanası
vardır ve **denetim kaydı**'na yazılır.
_Avoid_: NTP, saat senkronizasyonu

**Yalnız ses**:
Oynatıcıdaki açık bir düğmeyle başlatılan arka plan oynatma: görüntü bırakılır, ses devam eder;
düğmeye tekrar basınca aynı videonun görüntüsü geri gelir. Oynatma başına açılır, kalıcı değildir;
süre **günlük bütçe**'ye sayılır ve bütçe/pencere bitince durur.
_Avoid_: ses modu, podcast modu, arka plan sesi
