# Kamu deposu ve gizlilik temizliği

## Bağlam

v1 kodu kapandı (`docs/v1-kapanis.md`). Sıradaki hedef, ürün sahibinin ailesiyle ilk gerçek
kullanım; ardından ürün sahibinin çevresindeki birkaç aile (≈3–10 cihaz); kamuya açık yayın
daha sonra.

- Her çocuk cihazı bağımsızdır: **hesap yok, senkron yok**. Her cihaz kendi PIN'i, allowlist'i,
  bütçesi ve geçmişiyle yaşar.
- Ürün sahibinin telefonu geliştirme cihazı olarak kalır. Çocuk cihazlarına **ilk günden yalnız
  imzalı release derlemeleri** kurulur: debug ve release aynı `applicationId`'yi (`dev.eytb`)
  paylaşır, bu yüzden release debug'ın üzerine kurulamaz — geçiş tek seferlik bir veri silme
  gerektirir. Geliştirme telefonundaki veri harcanabilirdir.
- Bugünkü sürüm 0.1.0 / versionCode 1; repoda henüz **git remote yok**. İmza mekanizması hazır:
  `docs/release/signing.md`, sertifika SHA-256
  `dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03`, anahtar dosyaları
  `~/.eytb-keys/` altında (tek kopya; yedeği henüz yok).
- Lisans GPL-3.0: ikili dağıtım kaynağın erişilebilir olmasını gerektirir.

## Karar

### Kamu deposu

- İlk APK paylaşılmadan önce kaynak **herkese açık** GitHub deposu `AHMETBAYIR/eytb` olarak
  yayınlanır (GPL-3.0).
- Tek depo devam eder; geçmişi düzleştirilmiş bir dışa aktarım yapılmaz.

### Gizlilik temizliği (seçenek 2)

- **69 takip edilen ekran görüntüsü** repodan çıkarılır ve ürün sahibinin makinesinde özel bir
  yere taşınır (`reports/` 57, `.scratch/` 11, `docs/` 1); metin dosyaları repoda kalır.
- Çocuğun ilk adı 12 takip edilen dosyada geçer (kod yorumları ve testler; ör.
  `playback/.../UsageMeter.kt`, üç test dosyası). Ad, nötr yer tutucu **"Deniz"** ile değiştirilir.
- Git geçmişi **bir kez** yeniden yazılarak her iki iz de (görseller ve ad) geçmişten silinir;
  ardından itilir. **Bütün commit kimlikleri değişir**; eski kimliklere atıf yapan dokümanlara
  not eklenir.
- Her push'tan önce bir **sır taraması** çalıştırılır.

### Dağıtım, güncelleme ve tanılama

- İmzalı sürümler GitHub Releases'te yayınlanır; yanında `SHA256SUMS` bulunur (runbook:
  `docs/release-runbook.md`, imza: `docs/release/signing.md`).
- Ebeveyn ekranında **"Güncellemeleri denetle"** düğmesi vardır ve
  `https://github.com/AHMETBAYIR/eytb/releases` adresini tarayıcıda açar. **Uygulamada güncelleme
  ağ kodu yoktur, hiçbir şey otomatik değildir** (ticket 11 ile tutarlı).
  > **Not (ADR-0034):** Bu kural ürün sahibi kararıyla değiştirildi. Düğme artık sabit GitHub
  > Releases API'sini elle denetler, kullanıcı dokunuşuyla APK indirir, SHA-256 + imza
  > doğrular ve sistem kurulum ekranını açar; ayrıntı `docs/adr/0034-uygulama-ici-guncelleyici.md`.
  > 0.12.0'dan itibaren ayrıca **günde bir** otomatik denetim yapar (yalnız uygulama açıkken)
  > ve yeni sürümü popup ile bildirir — aşağıdaki "kendiliğinden ağa çıkmaz" ifadesinin bilinçli istisnası.
- İlk paylaşılan sürüm **0.2.0** (versionCode 2)'dir.
- İmzalı derlemelerde ebeveyn ekranındaki **"Tanılama"** kartı tek dosyalık bir rapor sunar
  (uygulama detayı ticket'ta: 80).

### Sıra (çocuk cihazı kurulmadan önce)

Çocuk cihazı kurulumundan önce kapanacak engeller sırasıyla:

1. Cihazda indirme testi (indirme çekirdeği `7a452f0` ile yeniden yazıldı)
2. İndeks migration 2→3 doğrulaması/düzeltmesi (indeks derinliği `82d8371` ile 500→2000)
3. Sıfırlama yarışının doğrulanması/düzeltmesi
4. Saat işi (ADR-0012; ticket 78–79)
5. Tanılama raporu (ticket 80)
6. "Güncellemeleri denetle" düğmesi (81) + depo temizliği/kamu deposu (82) + 0.2.0
7. Kurulum rehberi (ticket 83)

Arka planda oynatma bundan sonra 0.3.0'da gelir (ADR-0013; ticket 84). R8 küçültmesi ve dil
filtresi ertelendi.

## Açık noktalar

- Anahtarın yedeği alınması bu kararın parçası değildir; `docs/release/signing.md` §4'te insan
  adımı olarak durur.
- Sır taramasının aracı/komutu, görsel taşıma sonrası metin bağlantılarının ne olacağı ve
  ebeveyn ekranındaki düğme/rapor yerleşimi uygulama detayı ticket'ta (81, 82, 83).
- İndirmenin, indeks migration'ının ve sıfırlama yarışının ayrıntılı kabul ölçütleri bu ADR'nin
  kapsamı dışında; sıra burada kayıtlıdır.

## Consequences

- İlk paylaşılan APK'dan önce depo kamuya açıktır, gizlilik temizliği tamamlanmıştır ve tüm
  commit kimlikleri değişmiştir; eski kimliklere atıflar notludur.
- Debug'dan release'e geçen her cihaz bir kez veri kaybeder (`applicationId` aynı); çocuk
  cihazlarına debug kurulmaz.
- Güncelleme kontrolü kullanıcıyı tarayıcıya çıkarır; uygulama kendiliğinden ağa çıkmaz. *(ADR-0034: tarayıcı yolu kaldırıldı; 0.12.0'dan itibaren günde bir güncelleme denetimi hariç uygulama kendiliğinden ağa çıkmaz.)*
- Çok cihazlı kullanımda senkron/hesap yoktur; cihazlar birbirinden bağımsızdır.
