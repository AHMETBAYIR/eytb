# 83: Kurulum rehberi — `docs/kurulum.md`

**What to build:** Diğer aileler için tek sayfalık Türkçe kurulum rehberi `docs/kurulum.md`;
yayın sayfasından bağlantı verilir.

**Blocked by:** 82 (ve sıranın 1–6. maddeleri) — çocuk cihazı kurulumundan önceki son madde (7)

**Status:** backlog

## İçerik (tek sayfa, diğer aileler için)

1. **APK kurulumu:** imzalı release APK'sını indirme ve "bilinmeyen kaynaklar" iznini açıp kurma.
2. **PIN:** ilk PIN kurulumu ve ebeveyn modu; PIN unutulursa ne olacağı (uygulama detayı ticket'ta).
3. **Kanal ekleme:** kanal allowlist'e kanal ekleme.
4. **Bütçe ve program penceresi:** günlük bütçe ve izinli saat aralığı ayarı.
5. **Güncelleme:** "Güncellemeleri denetle" → GitHub Releases → yeni imzalı APK'yı üzerine
   kurma; otomatik güncelleme yok.
6. **Hata bildirimi:** Ebeveyn → **Tanılama** → **Dışa aktar** → paylaşım sayfasından
   geliştiriciye gönderme; hiçbir şeyin otomatik gönderilmediği ve raporda izleme geçmişi,
   video başlığı veya arama olmadığı açıkça yazılır.

## Kural

- Hedef kitle diğer ebeveynler; geliştirici jargonu yok, adımlar sırayla ve ekrandaki
  etiketlerle aynı.
- Rehberdeki her UI etiketi uygulamadakiyle birebir aynı ("Tanılama", "Dışa aktar",
  "Güncellemeleri denetle").
- Yayın sayfasından (GitHub Releases / sürüm notları) `docs/kurulum.md` bağlantısı verilir.

## Açık sorular (uygulama detayı ticket'ta)

- Geliştiriciye gönderim kanalı (e-posta adresi / hesap / bağlantı) bu kararda açık; rehberdeki
  somut yönlendirme ticket'ta netleşir.
- Yayın sayfasından bağlantının biçimi (tam URL mi, göreli mi).
- PIN unutulursa "tüm veriyi sıfırla" adımının rehberde ne kadar anlatılacağı.

## Kabul

- [ ] `docs/kurulum.md` tek dosya/tek sayfa; altı başlık yukarıdaki sırayla var.
- [ ] Cihaz/UI etiketleri birebir eşleşiyor (kaynak karşılaştırması; `op ui` ile doğrulama).
- [ ] Rehberdeki adımlar sıfırdan bir cihazda uygulanarak doğrulandı (ekran görüntüsü/kanıt).
- [ ] Yayın sayfasında/sürüm notlarında `docs/kurulum.md` bağlantısı var ve açılıyor.
- [ ] "Tanılama → Dışa aktar → geliştiriciye gönder" adımı ve "otomatik gönderim yok / izleme
      geçmişi yok" ifadeleri rehberde mevcut.
