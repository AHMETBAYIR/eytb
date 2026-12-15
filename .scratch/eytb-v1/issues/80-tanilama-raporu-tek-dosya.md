# 80: Tanılama raporu — tek düz metin dosya

**What to build:** Ebeveyn ekranındaki **"Tanılama"** kartı (ticket 76) tek düz metin rapor
(UTF-8, bölüm başlıklı) üretir ve Android paylaşım sayfasıyla (`ACTION_SEND`) paylaşılır. Rapor
0.2.0 imzalı derlemesinde de vardır; ağ kodu içermez.

**Blocked by:** — (çocuk cihazı kurulumundan önceki sıranın 5. maddesi; 82'den önce)

**Status:** backlog

## Rapor bölümleri

Tek dosya, UTF-8, düz metin, bölüm başlıklı:

- Sürüm + derleme kimliği (ad + sürüm kodu; derleme kimliğinin tam tanımı uygulama detayı ticket'ta)
- Cihaz modeli + Android sürümü (API seviyesi)
- Profil sayısı (adlar değil)
- Kanal **adı + kimlik** listesi (izinli kanallar)
- Program penceresi / bütçe (hangi alanların yazılacağı uygulama detayı ticket'ta)
- Çökme raporları özeti (ticket 73–76)
- Çıkış nedenleri (ticket 75)
- İndeks ve indirme durumları — **sayılar** (durum/sayı; başlık değil)
- Hata sayaçları (ticket 77: `FailureKind` sayıları)

**Asla yazılmaz:** izleme geçmişi, video başlıkları, arama terimleri.

## Kural

- Paylaşım Android share sheet ile: `FileProvider` + `ACTION_SEND`; hedefi veli seçer.
- **Ağ kodu yok**: rapor cihazda üretilir, hiçbir şey otomatik gönderilmez (ticket 76'nın
  "Hiçbir şey otomatik gönderilmez" vaadi korunur).
- Çocuk modunda görünmez (PIN arkasında).

## Açık sorular (uygulama detayı ticket'ta)

- "Derleme kimliği" tam olarak neyi taşır (örn. kısa commit karması, derleme türü)?
- Pencere/bütçe bölümünde yalnız ayarlar mı, yoksa kullanılan/kalan süre de mi olacak? (İzleme
  geçmişi yine yasak.)
- Kanal listesinin sıralaması/biçimi.
- Rapor dosya adı biçimi ve bölüm başlıklarının tam metinleri.

## Kabul

- [ ] Rapor tek dosya, UTF-8, bölüm başlıklı; yukarıdaki bölümlerin hepsi var (bölüm başlığı testi).
- [ ] Sentinel testi: `gecmis rapora girmez` — önceden geçmişe bir video başlığı yazılıp rapor
      üretilir; başlık dosyada **yok**, rapor yine kullanılabilir bölümler taşır.
- [ ] Sentinel testi: `video basligi rapora girmez` (geçmişten bağımsız) ve
      `arama terimi rapora girmez`.
- [ ] Test: raporda ağ çağrısı yok / sınıf taramasında ağ tipi kullanılmıyor; paylaşım
      `ACTION_SEND`.
- [ ] Çocuk modunda görünmez (PIN koşulu testi).
- [ ] Cihaz kanıtı: Ebeveyn → Tanılama → Dışa aktar dosyayı paylaşım sayfasında açıyor; dosya
      içeriği okunuyor; ekran görüntüsü + `dump`.
