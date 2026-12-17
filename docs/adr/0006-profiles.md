# Çok çocuklu profil: tek uygulama, çocuk başına ayrı sınır

Ürün sahibi kararı: uygulama **birden fazla çocuk** için kullanılır. Her çocuğun kendi
allowlist'i, kendi günlük süresi, kendi program penceresi, kendi kanal sınırları ve kendi
geçmişi olur. Tek ebeveyn PIN'i hepsini yönetir.

Gerekçe: hedef kitle **4–15 yaş**. 4 yaşındaki için 4 kanal ve 30 dakika, 13 yaşındaki için
20 kanal ve 180 dakika doğru cevap. Tek liste bu aralığa hizmet edemez; ortak liste küçük
çocuğu abisinin içeriğine maruz bırakır.

## Kararlar

| Karar | Seçim |
|---|---|
Allowlist | **Profil başına** |
Günlük süre | **Profil başına** |
Program penceresi | **Profil başına** |
Kanal sınırı | **Profil başına**, toplamdan **bağımsız** (ikisinden önce dolan durdurur) |
PIN | **Tek ebeveyn PIN'i**; profiller PIN'siz seçilir |
Profil değiştirme | Açılışta seçim + uygulama içinde üstten; **şifre yok** |
Tek profil varsa | Seçim ekranı **hiç gösterilmez**, doğrudan o profile girilir |

## Veri modeli sonucu

Bugün `usage(cycle_start_ms, channel, minutes, carry_ms)` — tek çocuk varsayımı. Profil
gelince:

```
usage(cycle_start_ms, profile_id, channel, minutes, carry_ms)
profiles(id, name, position, allowlist_json, budget_minutes, window_start, window_end, caps_json)
```

**Taşıma:** mevcut kurulumun kullanımı ve ayarları `default` profiline devredilir; 46 dakikalık
geçmiş kullanım **kaybedilmez** (ölçülmüş bir sayı, sessizce sıfırlamak veri kaybıdır).

## Considered Options

- **Ortak allowlist, profil başına yalnız süre**: daha az iş, ama asıl gerekçeyi (yaşa uygun
  içerik) çözmez. Reddedildi.
- **Profil başına PIN**: 4 yaşındaki için kullanılamaz. Reddedildi.

## Consequences

- **Kalan ticket'ların beşi bu modelin üstüne yazıyor** (12, 18, 19, 20, 21) — bu yüzden
  profil işi onlardan **önce** gelir; sırası değişti.
- `:gate`'in motor sağlayıcısı (`provider`) zaten aktif allowlist'i okuyor: profil desteği
  sağlayıcının içinde çözülür, `GatedContentSource` imzası **değişmez** (ADR-0001 korunur).
- Kaçış yolu olarak kalan şey: çocuk kardeşinin profilini seçebilir. Ürün sahibi "çocuk
  heklemeyecek" varsayımını kabul etti (Q1); bu bir güvenlik iddiası değil, bir düzen.

## Basit görünüm reddedildi

4 yaşındaki için "büyük thumbnail, yazısız satır" seçeneği düşünüldü ve **ürün sahibi reddetti**:
tek arayüz kalır. Sonuç: 15 yaşındaki küçümsenmez, 4 yaşındaki yetişkin yoğunluğunda bir ekran
kullanır. Bu bir tasarım ödünü değil, bilinçli bir seçim — ikinci bir görünüm, her liste ekranının
iki kez doğru olmasını gerektirir ve bakım yükü ikiye katlanır.

## Profil silme (onaylı)

Silme, ne kaybedileceğini **sayıyla** söyler ve onay ister: "`Ayşe` silinsin mi? 34 sa 12 dk
kullanım, 118 geçmiş kaydı, 3 liste silinecek." Sessiz veri kaybı yok.

## Ek (2026-12-17): ebeveyn ekranında hedef profil seçimi (kanal yönetimi)

Profil başına kanal ekleme, açık profili değiştirmeyi gerektiriyordu (üst bardaki profili
değiştirmek çocuğun kullandığı aktif profili de değiştiriyor ve ebeveyn rotasından çıkarıyordu).
Artık **Ebeveyn → Kanallar** akışında bir **"Kanal ekleme profili"** seçici var: ebeveyn açık
profili değiştirmeden dilediği profili seçer; "Kanal ekle", "Liste içe aktar" ve "Kanallar"
(çıkarma + tavan) kartları seçilen **hedef profile** okur/yazar. `ParentStore`/`ChannelHolder`/
`AppContainer` kanal işlemleri `profile: ProfileId` parametresi alır (eski çağrılar aktif profile
devar eder); aktif profil, feed, bütçe ve kapı kararları değişmez. Kart sırası: seçici → kanal
ekle → liste içe aktar → kanal listesi (hedef adı başlıklarda görünür).
