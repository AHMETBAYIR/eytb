# Sürüm ve cihaz kanıtı betikleri

## Bağlam

Her sürüm elle yapılan on adımdan geçiyordu (bump → testler → `--no-daemon assembleRelease` →
apksigner/aapt2/sha256 doğrulama → bump commit → tag → push → `gh release` → indirilen varlığı
`sha256sum -c`). Elle yapıldığında iki gerçek tuzak görüldü: (1) Gradle daemon'u eski ortamı
taşıdığı için imza sessizce `SKIPPED` kalabiliyor (bir kez `--no-daemon` gerekti); (2) sertifika
değişirse APK üzerine kurulamaz hale gelir ama bunu yalnız elle `apksigner` çıktısı söylüyordu.
Cihaz kanıtı da her seferinde aynı broadcast + `state.json` bekleme kalıbını tekrar ediyordu.

## Karar

- `tools/release.sh <sürüm> <versionCode> [--notes-file f] [--no-push] [--skip-tests]`:
  temiz ağaç + master + `~/.eytb-keys/passwords.env` kontrolü (değerler asla yazdırılmaz);
  JVM testleri (`:canary:test` dahil); `versionCode`/`versionName` sed ile; `--no-daemon
  :app:assembleRelease` ve çıktıda `release signing ENABLED` **zorunlu**; `apksigner` v2+v3
  `true` + sertifika sabiti (`dba0b010…`) doğrulaması; `aapt2` badging sürüm eşleşmesi; staging
  → notlar → tag/push/`gh release` → `gh release download` + `sha256sum -c`. Sabitler tek yerde.
- `tools/device-proofs.sh`: köprü çağrılarını toplar (`state`, `dbg`, `tracks`, `appearance`,
  `ui` → `tools/ui.sh`, `logs`, `screenshot`, `install`). `state.json` değişimi **nanosaniye
  mtime + içerik özeti** ile beklenir ve `before` damgası broadcast'ten **önce** alınır: hız
  önbelleklerinden sonra `op tracks` ~0,2 sn'de dönebiliyor ve yanlış sıra "değişmedi" sanıyordu.
- Kural değişmez: cihazda kanıt tap değil köprü; uçak modu yasak; `ui.sh` etiket-eşleşme
  kuralları tek yerde kalır.

## Consequences

- `tools/release.sh` `--help`/`bash -n` doğrulandı; imza doğrulama sabiti AGENTS.md'deki
  sertifikayla aynı. İlk gerçek kullanım bir sonraki sürümde (bu commit sürüm yayınlamaz).
- `tools/device-proofs.sh tracks j6F-bXTR2K0` ve `appearance datasaver off` cihazda çalıştı;
  `tools/README.md` iki betiğin kullanımını belgeliyor.
