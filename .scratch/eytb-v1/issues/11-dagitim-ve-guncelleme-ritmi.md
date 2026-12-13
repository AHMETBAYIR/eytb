# 11: Dağıtım ve güncelleme ritmi

**What to build:** Uygulama kurulabilir bir APK olarak çıkıyor ve extractor yükseltmesi tek satırlık, tekrarlanabilir bir işlem. Kırılma olduğunda canary haber veriyor, release elle acele edilmiyor.

**Blocked by:** 01 (canary), ve pratikte diğer ticket'lar olgunlaştıkça

**Status:** backlog — **ürün sahibi erteledi** ("APK imzalama işini daha sonraya bırak").

> Keystore parolası insan adımı olduğu için bu ticket en sona alındı. Kod tarafı hazır:
> `docs/release/signing.md` runbook + F-Droid metadata + dependency verification duruyor.

**Kısmen yapıldı:** F-Droid metadata'sı, `verification-metadata.xml` (608 bileşen) ve sürüm runbook'u hazır. Eksik: **imzalı APK** — runbook var, imza atılmadı. Lisans ADR-0005 ile GPL-3.0 oldu ("or later" kalktı).

- [ ] İmzalı bir APK üretilebiliyor; sürüm numarası ve imza anahtarı belgeli
- [ ] F-Droid metadata'sı hazır (açıklama, lisans GPL-3.0, ekran görüntüleri)
- [ ] Kaynak, GPL-3.0 uyarınca yayınlanıyor; atıf ve lisans dosyası doğru
- [ ] Extractor yükseltme adımları yazılı: sürümü değiştir, canary'yi çalıştır, duman testini yap
- [ ] Canary kırmızıyken release yapılmıyor
- [ ] Uygulama hiç analytics, çökme raporlama veya hesap içermiyor
