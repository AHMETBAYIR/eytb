#!/usr/bin/env bash
# tools/emulator-test.sh — instrumentation testlerini **emülatörde** koştur (ADR-0024).
#
# Neden: `:index-room:connectedDebugAndroidTest` bu cihazda iki nedenle çalışmıyor:
# (1) Gradle'ın `$ANDROID_HOME/platform-tools/adb`'si Termux'ta çalışmıyor ("Could not
# determine adb version"); (2) bağlı 3 cihaz (fiziksel telefon + iki wifi takma adı + emülatör)
# birden görülünce testler yanlışlıkla **kullanıcının telefonunda** koşuyor ve kurulum
# çakışıyor (`INSTALL_FAILED_DUPLICATE_PACKAGE`). Bu betik yalnız emülatöre kurar ve
# `am instrument` ile koşar.
#
# Kullanım:
#   tools/emulator-test.sh                       # :index-room:LocalFtsIndexDeviceTest (14)
#   tools/emulator-test.sh <modül> [sınıf]       # örn: tools/emulator-test.sh index-room dev.eytb.index.room.*;
# Ortam: EYTB_EMU (varsayılan emulator-5554), ADB (adb).
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
MODULE=${1:-index-room}
CLASS=${2:-dev.eytb.index.room.LocalFtsIndexDeviceTest}
EMU=${EYTB_EMU:-emulator-5554}
ADB=${ADB:-adb}
export ANDROID_HOME=${ANDROID_HOME:-/data/data/com.termux/files/usr/opt/android-sdk}

# **Emülatör olduğu özellikle kanıtlanır** (2026-12-16: `emulator-5554` aslında telefonun
# takma adıydı; debug yüklemek için release kaldırıldı, kullanıcı verisi silindi). Emülatör
# değilse hiçbir şey kurulmaz — hata kodu 1. Bkz. `tools/assert-emulator.sh`.
"$ROOT/tools/assert-emulator.sh" "$EMU"

[ "$("$ADB" -s "$EMU" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] || {
    echo "emülatör hazır değil: $EMU (sys.boot_completed != 1)" >&2; exit 1; }

echo "== assemble androidTest ($MODULE)"
./gradlew ":$MODULE:assembleDebugAndroidTest"
APK=$(find "$MODULE/build/outputs/apk/androidTest/debug" -name "*androidTest.apk" | head -1)
[ -f "$APK" ] || { echo "androidTest APK yok: $MODULE" >&2; exit 1; }
PKG=$("/data/data/com.termux/files/usr/bin/aapt2" dump badging "$APK" 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
RUNNER=$("/data/data/com.termux/files/usr/bin/aapt2" dump xmltree "$APK" --file AndroidManifest.xml 2>/dev/null | sed -n 's/.*android:name(0x01010003)="\([^"]*AndroidJUnitRunner\)".*/\1/p' | head -1)
[ -n "$PKG" ] && [ -n "$RUNNER" ] || { echo "paket/runner okunamadı ($PKG / $RUNNER)" >&2; exit 1; }

echo "== install $PKG -> $EMU"
"$ADB" -s "$EMU" install -r -t "$APK" | tail -1

echo "== am instrument ($CLASS)"
"$ADB" -s "$EMU" shell am instrument -w -e class "$CLASS" "$PKG/$RUNNER" | tr -d '\r' | tail -8
