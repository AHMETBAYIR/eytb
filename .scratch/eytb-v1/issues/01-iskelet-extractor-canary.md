# 01: İskelet, extractor bağımlılığı ve günlük canary

**What to build:** Uygulama kurulup açılıyor ve gerçekten YouTube'dan veri çekebiliyor. Extractor sürümlenmiş bir bağımlılık olarak geliyor, ve her gün otomatik bir kontrol bunun hâlâ çalıştığını kanıtlıyor. Bu ticket'ın işi "ürün" değil, ürünün üzerine kurulacağı zeminin çürük olmadığını göstermek.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Uygulama boş bir ekranla da olsa açılıyor; `minSdk 26`, `targetSdk 36`
- [ ] Extractor, upstream bir **sürüm** olarak tüketiliyor — sürüm numarası tek satırda, kod kopyası yok
- [ ] Extractor, upstream bir **etiket** olarak tüketiliyor: `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (JitPack), sürüm tek satırda, kod kopyası yok. **Commit hash'i kullanma** — çok modüllü JitPack commit derlemeleri bozuk (`timeago-parser` eksik, `NoSuchMethodError`).
- [ ] Bilinen bir videonun (`jNQXAC9IVRw`, "Me at the zoo") **oynatılabilir stream URL'i** gerçekten çekilebiliyor; assertion `getVideoOnlyStreams()` + `getAudioStreams()` üzerinde, **`getVideoStreams()` değil** (VISIONOS DASH-only, o metot 0 döner)
- [ ] Canary, URL'de `pot=` olmadığını ve medya URL'inin gerçekten 206 döndüğünü doğruluyor
- [ ] `kotlin-stdlib` çalışma zamanında açıkça eklenmiş (extractor POM'u bunu bildirmiyor)
- [ ] WebView/BotGuard bağımlılığı **yok** — bu sürümde PO token gerekmiyor (`docs/research/extractor-spike.md`)
- [ ] CI'da günlük canary işi var; çekme başarısız olursa kırmızı oluyor
- [ ] Canary çıktısı hangi extractor sürümüyle çalıştığını yazıyor
- [ ] Canary kırmızıyken release akışı duruyor
