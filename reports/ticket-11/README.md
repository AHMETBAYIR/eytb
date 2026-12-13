# Ticket 11 — kanıt (2026-12-13)

Bu klasör, imzalı APK'nın ve sürüm ritminin **ölçülmüş** kanıtını tutar. Anlatı:
`docs/release/signing.md` (imza) ve `docs/release-runbook.md` (§2, §7).

## İmza

```
$ . ~/.eytb-keys/passwords.env && ./gradlew --stop && ./gradlew :app:assembleRelease
eytb: release signing ENABLED — keystore /data/data/com.termux/files/home/.eytb-keys/eytb-release.jks,
  alias 'eytb', certificate SHA-256 dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03
BUILD SUCCESSFUL

$ ls -l app/build/outputs/apk/release/app-release.apk
-rw------- 13075110 app/build/outputs/apk/release/app-release.apk
$ sha256sum app/build/outputs/apk/release/app-release.apk
d144e589a651ccb632bc647ae3a4da9fc861fcb59da66f9fe0ca1349bacd0f74

$ apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true

$ apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
V3.0 Signer: certificate DN: CN=eytb, O=eytb, C=TR
V3.0 Signer: certificate SHA-256 digest: dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03
V3.0 Signer: certificate SHA-1 digest: 51d386cdf441f713d7bbaa7a3c2949bedd5040a1
V3.0 Signer: certificate MD5 digest: 0e294ab52feec24899d47ab3a922fc3a

$ ./gradlew :app:signingReport      # bağımsız ikinci görüş
Variant: release / Config: release
Store: /data/data/com.termux/files/home/.eytb-keys/eytb-release.jks
Alias: eytb
SHA-256: DB:A0:B0:10:E7:9D:DE:3D:61:88:8C:42:E7:4F:DA:AB:41:8C:C4:C0:2A:64:37:C0:F8:32:ED:BE:91:51:3B:03
Valid until: Thursday, April 30, 2054
```

APK SHA-256 yalnız bu derleme içindir; **sertifika** SHA-256 kalıcıdır. İki ardışık derleme
aynı boyutu (13.075.110 … 13.485.666) ve **farklı** APK özetini verdi (`63c29ec9…`, `61948a9b…, `d144e589…`) — yani
bayt-bayt yeniden üretilebilirlik henüz yok; F-Droid `Binaries` önkoşulu bu (runbook §6.3).

## Atlanan yol (ortamda parola yok)

```
$ env -u EYTB_KEYSTORE_PASSWORD -u EYTB_KEY_PASSWORD ./gradlew :app:assembleRelease
eytb: release signing SKIPPED — no EYTB_KEYSTORE_PASSWORD (or EYTB_KS_PASS) in the environment,
  so :app:assembleRelease produces an UNSIGNED APK. … If you did export it in this shell, the
  running Gradle daemon still has the environment it was started with: ./gradlew --stop, then build again.
BUILD SUCCESSFUL
$ ls app/build/outputs/apk/release/*.apk
app/build/outputs/apk/release/app-release-unsigned.apk
```

## Release derlemesinde gizlilik denetimi

```
izinler: INTERNET · ACCESS_NETWORK_STATE · WAKE_LOCK · FOREGROUND_SERVICE ·
         FOREGROUND_SERVICE_MEDIA_PLAYBACK · POST_NOTIFICATIONS
         (+ dev.eytb.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION, AndroidX'in kendi izni)
allowBackup="false"

releaseRuntimeClasspath (702 satır) içinde
  firebase|crashlytics|play-services|analytics|sentry|bugsnag|appcenter|instabug|datadog|amplitude|mixpanel
  -> eşleşme yok

release APK (4 dex): dev/eytb/MainActivity var (kontrol), dev/eytb/debug/DebugBridge 0
app-debug.apk (kontrol): dev/eytb/debug/DebugBridge 31 eşleşme  -> grep duyarlı
```

## Testler

681 test / 0 hata: policy 49 · gate 47 · auth 18 · data-index 8 · data-extractor 21 ·
lists 21 · playback 172 · index-room 114 · download 200 · app 31.

## Cihaz

* `dump` (broadcast + `state.json`): profil "Deniz", allowlist 2 kanal
  (`UCQZc4xaRHJvDwdPegKtNTHQ` Baklava, `UC4QobU6STFB0P71PMvOGN5A` jawed), bütçe 60 dk,
  kalan 37 → ikinci dump'ta 36 (defter canlı), pencere 07:00–22:00, `parentUnlocked:false`, denetimde 1 `CHANNEL_NOT_ALLOWED`.
* Ekran görüntüleri: `01-izle.png` (profil seçimi — F-Droid görselinin kaynağı),
  `02/03/04` sırasında cihazda başka bir uygulamanın (`io.github.aedev.flow`) PiP penceresi
  açıldı; o kareler yalnız "cihaz gerçekten kullanılıyordu" kanıtı, ürün görseli değil.
* Bitince `adb -s localhost:5555 shell am force-stop dev.eytb`.
