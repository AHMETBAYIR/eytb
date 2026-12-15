# 82: Depo temizliği + kamu deposu + 0.2.0

**What to build:** Gizlilik temizliğini bitirip kaynağı `AHMETBAYIR/eytb` herkese açık deposuna
taşı; ilk paylaşılan imzalı sürümü **0.2.0** (versionCode 2) olarak GitHub Releases'te
`SHA256SUMS` ile yayınla (ADR-0014).

**Blocked by:** 78, 79, 80, 81; sıranın 1–3. maddeleri (cihazda indirme testi, indeks migration
2→3 doğrulaması/düzeltmesi, sıfırlama yarışı doğrulaması/düzeltmesi)

**Status:** backlog

## Depo temizliği (seçenek 2, bir kez)

- [ ] **69 takip edilen ekran görüntüsü** repodan çıkarılıp ürün sahibinin makinesinde özel bir
      yere taşınır: `reports/` 57, `.scratch/` 11, `docs/` 1. Metin dosyaları repoda kalır.
- [ ] Çocuğun ilk adı **12 takip edilen dosyada** (kod yorumları ve testler; ör.
      `playback/.../UsageMeter.kt`, üç test dosyası) nötr yer tutucu **"Deniz"** ile değiştirilir.
      Ad, yeni yazılan dosyalarda da geçmez.
- [ ] Git geçmişi **bir kez** yeniden yazılır: görseller ve ad tüm commit'lerden silinir. Depo tek
      depo olarak devam eder; düzleştirilmiş/dışa aktarılmış kopya yapılmaz.
- [ ] **Bütün commit kimlikleri değişir.** Eski kimliklere (`82d8371`, `d152e95`, `0e24f1f`,
      `7a452f0` gibi) atıf yapan dokümanlara "yeniden yazım öncesi kimlik" notu eklenir; bu turda
      yazılan dokümanlar dahil grep ile taranır.
- [ ] Push öncesi **sır taraması** (çalışma ağacı + yeniden yazılmış geçmiş) temiz;
      `~/.eytb-keys/` ve parolalar repoda yok; tarama sonucu kanıt olarak kaydedilir.

## Kamu deposu ve 0.2.0

- [ ] `AHMETBAYIR/eytb` herkese açık depo oluşturulur, geçmiş push edilir (bugün remote yok).
- [ ] Sürüm **0.2.0 / versionCode 2** (bugün 0.1.0 / 1). 0.2.0, 78–81'i içerir.
- [ ] Canary yeşil; imzalı APK `docs/release/signing.md` ve `docs/release-runbook.md` izlenerek
      üretilir (dağıtılan artefakt x86_64'te, aapt2 override olmadan). Sertifika SHA-256
      `dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03` doğrulanır
      (`apksigner verify --print-certs` + `signingReport`).
- [ ] GitHub Releases: imzalı APK + GPL-3.0 kaynak tarball'ı + `SHA256SUMS`; `sha256sum -c
      SHA256SUMS` geçer; sürüm etiketi 0.2.0 (`v0.2.0`, runbook biçimi).

## Kapsam dışı / açık

- Anahtarın tek kopyası var, yedeği yok; yedekleme bu ticket'ın işi değil
  (`docs/release/signing.md` §4 insan adımı).
- R8 küçültmesi ve dil filtresi **ertelendi**; 0.2.0 kapsamında değil.
- Sır taraması aracı/komutu ve görsel taşıma sonrası metin bağlantıları uygulama detayı ticket'ta.

## Kabul

- [ ] Yeniden yazım sonrası `git log`/`git grep` ile eski ad ve kaldırılan görseller geçmişte 0
      eşleşme; "Deniz" yer tutucu yerinde.
- [ ] 69 görsel çalışma ağacında yok (sayım 0), metin dosyaları duruyor; özel arşivde 69 görsel
      var.
- [ ] Depo public, `AHMETBAYIR/eytb`; `git remote -v` doğru; 0.2.0 etiketi ve release yayında.
- [ ] `apksigner verify` imzalı; sertifika SHA-256 eşleşiyor; `SHA256SUMS` doğrulanıyor.
- [ ] Sır taraması temiz (kayıt).
