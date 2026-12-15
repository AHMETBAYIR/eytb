#!/usr/bin/env bash
# tools/release.sh — bir sürümü baştan sona yayınla (ADR-0023).
#
# Neden var: her sürümde elle yapılan adımlar (versionCode/Name bump → testler →
# `--no-daemon :app:assembleRelease` → apksigner/aapt2/sha256 doğrulama → bump commit →
# tag → push → gh release → indirilen varlığı sha256sum -c ile doğrulama) uzun ve hataya
# açıktı (signing env'i daemon'a taşınmazsa imza sessizce atlanıyordu).
#
# Kullanım:
#   tools/release.sh 0.6.0 11                       # tam sürüm akışı
#   tools/release.sh 0.6.0 11 --notes-file not.md   # özel release notu
#   tools/release.sh 0.6.0 11 --no-push             # yalnız yerel: bump commit + tag
#   tools/release.sh 0.6.0 11 --skip-tests          # test adımını atla
#
# Ön koşullar: temiz çalışma ağacı, `~/.eytb-keys/passwords.env` (değerleri ASLA yazdırılmaz),
# `gh` oturumu, `ANDROID_HOME`. İmza sertifikası bu betikte sabittir; farklıysa **durur**.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

VERSION=${1:-}
CODE=${2:-}
shift 2 2>/dev/null || true

NOTES_FILE=""
DO_PUSH=1
RUN_TESTS=1
while [ $# -gt 0 ]; do
    case "$1" in
        --notes-file) NOTES_FILE=${2:-}; shift 2 ;;
        --no-push) DO_PUSH=0; shift ;;
        --skip-tests) RUN_TESTS=0; shift ;;
        -h|--help) sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "bilinmeyen argüman: $1" >&2; exit 2 ;;
    esac
done

if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ || ! "$CODE" =~ ^[0-9]+$ ]]; then
    echo "kullanım: tools/release.sh <major.minor.patch> <versionCode> [--notes-file f] [--no-push] [--skip-tests]" >&2
    exit 2
fi

ADB=${ADB:-adb}
export ANDROID_HOME=${ANDROID_HOME:-/data/data/com.termux/files/usr/opt/android-sdk}
EXPECTED_CERT="dba0b010e79dde3d61888c42e74fdaab418cc4c02a6437c0f832edbe91513b03"

step() { printf '\n== %s\n' "$*"; }
fail() { echo "HATA: $*" >&2; exit 1; }

step "ön koşullar"
[ -z "$(git status --porcelain)" ] || fail "çalışma ağacı temiz değil — önce commit/clean"
[ "$(git rev-parse --abbrev-ref HEAD)" = "master" ] || fail "master dalında değilsiniz"
[ -f "$HOME/.eytb-keys/passwords.env" ] || fail "~/.eytb-keys/passwords.env yok"
[ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME" ] || fail "ANDROID_HOME yok/geçersiz"
git tag -l "v$VERSION" | grep -q . && fail "v$VERSION tag'i zaten var"
echo "sürüm=$VERSION versionCode=$CODE (mevcut: $(grep -o 'versionName = "[^"]*"' app/build.gradle.kts))"

step "testler (JVM birim)"
if [ "$RUN_TESTS" = 1 ]; then
    ./gradlew --no-daemon \
        :policy:test :gate:test :auth:test :data-index:test :data-extractor:test \
        :crash:test :index-room:testDebugUnitTest :download:testDebugUnitTest \
        :lists:test :playback:test :app:testDebugUnitTest :canary:test
else
    echo "(atlandı: --skip-tests)"
fi

step "sürüm bump'ı"
sed -i "s/versionCode = [0-9]*/versionCode = $CODE/; s/versionName = \"[^\"]*\"/versionName = \"$VERSION\"/" app/build.gradle.kts
grep -q "versionCode = $CODE" app/build.gradle.kts || fail "versionCode yazılamadı"
grep -q "versionName = \"$VERSION\"" app/build.gradle.kts || fail "versionName yazılamadı"
git add app/build.gradle.kts
git commit -q -m "$VERSION (versionCode $CODE): sürüm bump'ı"
echo "bump commit'i: $(git log --oneline -1)"

step "imzalı release APK (--no-daemon; env daemon'a taşınmasın)"
set -a; . "$HOME/.eytb-keys/passwords.env"; set +a
[ -n "${EYTB_KEYSTORE_PASSWORD:-${EYTB_KS_PASS:-}}" ] || fail "passwords.env içinde parola yok"
./gradlew --no-daemon :app:assembleRelease | tee "$ROOT/.release-build.log" | grep -E "release signing|BUILD" || true
grep -q "release signing ENABLED" "$ROOT/.release-build.log" || fail "imza ETKİN DEĞİL — passwords.env/daemon ortamı kontrol edin"

APK="app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || fail "APK üretilmedi: $APK"

step "doğrulama: imza, sertifika, sürüm, sha256"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
"$BT/apksigner" verify --verbose --print-certs "$APK" > .release-verify.log 2>&1 || fail "apksigner verify başarısız"
grep -q "Verifies" .release-verify.log || fail "APK doğrulanmadı"
grep -q "v2 scheme (APK Signature Scheme v2): true" .release-verify.log || fail "v2 imza yok"
grep -q "v3 scheme (APK Signature Scheme v3): true" .release-verify.log || fail "v3 imza yok"
# DİKKAT: apksigner'un imzacı etiketi build-tools sürümüne göre değişiyor: 36.0.0
# `Signer #1 certificate SHA-256 digest:`, 37.0.0 `V3.0 Signer: certificate SHA-256 digest:`.
# Eski desen (`^Signer #1 …`) yalnız ilkini eşliyordu; 0.9.1'in ilk koşusu (2026-12-16)
# özet **boş** döndüğü için `sertifika FARKLI:  (beklenen …)` ile durdu — APK v2+v3
# doğrulanıyordu ve sertifika doğruydu, desen eşleşmemişti. Etiketi bağlamadan **tek**
# özet alınır (`sort -u`); birden fazla imzacı/distinct özet varsa aşağıdaki eşitlik yine reddeder.
# `public key SHA-256 digest` satırı `certificate SHA-256 digest` desenine girmez.
CERT=$(sed -n 's/^.*certificate SHA-256 digest: //p' .release-verify.log | sort -u)
[ "$CERT" = "$EXPECTED_CERT" ] || fail "sertifika FARKLI: $CERT (beklenen $EXPECTED_CERT) — yayınlanmamalı"
AAPT2=""
# Termux'un yerel aapt2'si önce (SDK'daki build-tools aapt2'si x86_64 olabilir — exec edilemez).
for c in /data/data/com.termux/files/usr/bin/aapt2 "$ANDROID_HOME"/build-tools/*/aapt2; do
    if [ -x "$c" ] && "$c" version >/dev/null 2>&1; then AAPT2=$c; break; fi
done
[ -n "$AAPT2" ] || fail "aapt2 bulunamadı"
# DİKKAT: `| head -1` YASAK — `set -o pipefail` altında aapt2 SIGPIPE (141) alır ve `set -e`
# betiği sessizce öldürür (ölçüldü 2026-12-15, ilk gerçek koşu "doğrulama" adımında çıktısız
# durdu). `sed -n 1p` girdiyi sonuna kadar okur.
BADGE=$("$AAPT2" dump badging "$APK" 2>/dev/null | sed -n 1p)
echo "$BADGE" | grep -q "versionCode='$CODE'" || fail "APK versionCode eşleşmiyor: $BADGE"
echo "$BADGE" | grep -q "versionName='$VERSION'" || fail "APK versionName eşleşmiyor: $BADGE"
SHA=$(sha256sum "$APK" | awk '{print $1}')
SIZE=$(stat -c %s "$APK")
echo "APK: $SIZE B · sha256=$SHA"
echo "sertifika: $CERT (beklenenle aynı)"

step "release varlıklarını hazırla"
STAGE=$(mktemp -d "${TMPDIR:-/data/data/com.termux/files/usr/tmp}/eytb-release-XXXXXX")
cp "$APK" "$STAGE/eytb-$VERSION.apk"
(cd "$STAGE" && sha256sum "eytb-$VERSION.apk" > SHA256SUMS)
if [ -n "$NOTES_FILE" ]; then
    [ -f "$NOTES_FILE" ] || fail "notes dosyası yok: $NOTES_FILE"
    cp "$NOTES_FILE" "$STAGE/notes.md"
else
    cat > "$STAGE/notes.md" <<EOF
eytb $VERSION

## Kurulum
- İmzalı APK'yı (aşağıdaki ek) indir; önceki sürümün üzerine kurulur, veriler korunur.
  \`SHA256SUMS\` ile doğrula (\`sha256sum -c SHA256SUMS\`).
- Sertifika (önceki sürümlerle aynı): \`$EXPECTED_CERT\`
EOF
fi

if [ "$DO_PUSH" = 1 ]; then
    step "tag + push + gh release"
    git tag "v$VERSION"
    git push origin master "v$VERSION"
    # GitHub API ara sıra 500 dönebiliyor (ölçüldü 2026-12-15: ilk v0.6.0 denemesi HTTP 500,
    # aynı çağrı 20 sn sonra 201). 5 denemeye kadar bekle.
    n=1
    until gh release create "v$VERSION" --title "eytb $VERSION" --notes-file "$STAGE/notes.md" \
        "$STAGE/eytb-$VERSION.apk" "$STAGE/SHA256SUMS" >/dev/null 2>&1; do
        [ "$n" -ge 5 ] && fail "gh release create 5 denemede başarısız (ağ/API) — tag itildi, varlıklar $STAGE altında"
        echo "  gh release create başarısız (deneme $n/5) — 10 sn sonra tekrar" >&2
        sleep 10; n=$((n + 1))
    done
    echo "release: $(gh release view "v$VERSION" --json url -q .url 2>/dev/null || echo '(url okunamadı)')"
    step "indirilen varlığı doğrula"
    DL="$STAGE/dl"; mkdir -p "$DL"
    gh release download "v$VERSION" -D "$DL"
    (cd "$DL" && sha256sum -c SHA256SUMS)
else
    step "yerel kaldı (--no-push): bump commit'i + v$VERSION tag'i yok"
fi

rm -f .release-build.log .release-verify.log
step "BİTTİ: eytb $VERSION (versionCode $CODE) — sha256 $SHA"
