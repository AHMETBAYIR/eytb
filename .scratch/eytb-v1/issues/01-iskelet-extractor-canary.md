# 01: İskelet, extractor bağımlılığı ve günlük canary

**What to build:** Uygulama kurulup açılıyor ve gerçekten YouTube'dan veri çekebiliyor. Extractor sürümlenmiş bir bağımlılık olarak geliyor, ve her gün otomatik bir kontrol bunun hâlâ çalıştığını kanıtlıyor. Bu ticket'ın işi "ürün" değil, ürünün üzerine kurulacağı zeminin çürük olmadığını göstermek.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Uygulama boş bir ekranla da olsa açılıyor; `minSdk 26`, `targetSdk 36`
- [ ] Extractor, upstream bir **sürüm** olarak tüketiliyor — sürüm numarası tek satırda, kod kopyası yok
- [ ] Bilinen bir videonun oynatılabilir akış bilgisi gerçekten çekilebiliyor (PO token yolu dahil)
- [ ] CI'da günlük canary işi var; çekme başarısız olursa kırmızı oluyor
- [ ] Canary çıktısı hangi extractor sürümüyle çalıştığını yazıyor
- [ ] Canary kırmızıyken release akışı duruyor
