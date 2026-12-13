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
_Avoid_: autoplay, öneriler, sıradaki video, kaldığın yerden

**Denetim kaydı**:
**İçerik kapısı**'nın reddettiği denemelerin kaydı: zaman, ret gerekçesi, video ve kanal. Kapı kararının **yan etkisidir** — kaydın yazılıp yazılmaması kararı değiştirmez. Yalnız cihazda tutulur, **profil** başına son N satırla sınırlıdır, yalnız **ebeveyn modu**'nda görünür ve veli tek düğmeyle siler. **İzleme geçmişi**'nden ayrı bir dosyadır: biri silinince diğeri değişmez.
_Avoid_: log, audit trail, olay kaydı, günlük, analytics, telemetri
