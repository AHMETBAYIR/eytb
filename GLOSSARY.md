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
Çocuğun bir günde izleyebileceği toplam süre. İndirilmiş içerik de bu bütçeyi tüketir.
_Avoid_: limit, kota, süre sınırı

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
