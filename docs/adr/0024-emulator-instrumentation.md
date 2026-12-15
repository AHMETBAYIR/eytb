# Instrumentation testleri emülatörde `am instrument` ile

## Bağlam

Gerçek SQLite/FTS4 davranışını JVM testi kanıtlayamaz; `:index-room` bu yüzden
`src/androidTest` (`LocalFtsIndexDeviceTest`, 14 test) taşır. Ancak
`:index-room:connectedDebugAndroidTest` bu cihazda çalışmıyor: Gradle'ın
`$ANDROID_HOME/platform-tools/adb`'si Termux'ta çalışmıyor ("process hasn't exited / Could not
determine adb version"); `local.properties`'i gölge SDK'ya çevirince de AGP bağlı **tüm**
cihazlara (fiziksel telefon + iki wifi takma adı + emülatör) kurmaya çalışıyor ve
`INSTALL_FAILED_DUPLICATE_PACKAGE` ile yarıda kalıyor.

## Karar

`tools/emulator-test.sh <modül> [sınıf]`: yalnız `EYTB_EMU` (varsayılan `emulator-5554`)
üzerinde `:modül:assembleDebugAndroidTest` APK'sını `adb -s <emu> install -r -t` ile kurar,
paket + runner'ı `aapt2 dump badging/xmltree` ile okur ve
`adb -s <emu> shell am instrument -w -e class … <paket>/<runner>` koşar.

## Ölçüm ve bulgu

- Emülatör (Android 16, arm64) `sys.boot_completed=1`. İlk koşu **gerçek cihazda** koştu ve
  `arama_ekrani_profilin_allowlistine_gore_suzer` **FAILED** verdi:
  `expected:<[Kılıç Ustası, Kılıçlar Vadisi]> but was:<[Kılıçlar Vadisi, Kılıç Ustası]>`.
  Neden: `uploadedAt = null` olan iki satırda SQL `ORDER BY uploaded_at DESC, id DESC` son
  ekleneni öne alır; test ekleme sırasını bekliyordu. Testin konusu allowlist süzgeci olduğundan
  karşılaştırma kümeye çevrildi (sıra sözleşmesi ayrı konu).
- Düzeltilmiş APK emülatörde: `OK (14 tests)`, `Time: 0,163` — `tools/emulator-test.sh`
  uçtan uca çalıştı.

## Consequences

- CI/cihaz düzeni: instrumentation yalnız emülatörde; fiziksel cihazda debug app + köprü
  kanıtları (ADR-0023) ayrı kalır.
- Şu an tek `androidTest` kaynağı `:index-room`; `:app` için UI instrumentation testi yok
  (cihaz köprüsü + `tools/ui.sh` bu boşluğu şimdilik dolduruyor).
