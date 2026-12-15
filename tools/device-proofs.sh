#!/usr/bin/env bash
# tools/device-proofs.sh — cihaz kanıtı primitifleri (ADR-0023).
#
# Cihazda kanıt kuralı (AGENTS.md): **tap değil, debug köprüsü**; koordinat değil, etiket;
# uçak modu yasak. Bu betik köprünün (`dev.eytb.DebugBridge`) tekrar eden çağrı kalıbını
# toplar: broadcast gönder → `state.json` **değişene kadar** bekle → yazılanı bas.
#
# Kullanım:
#   tools/device-proofs.sh state                       # son state.json
#   tools/device-proofs.sh dbg dump                    # genel köprü çağrısı
#   tools/device-proofs.sh tracks j6F-bXTR2K0          # op tracks (kalite/altyazı/akış)
#   tools/device-proofs.sh tracks j6F-bXTR2K0 video-93 # seçili kaliteyle
#   tools/device-proofs.sh appearance datasaver on
#   tools/device-proofs.sh ui dump                     # tools/ui.sh'a devreder (dump/tap/...)
#   tools/device-proofs.sh logs "kaynak hazır"         # Eytb* loglarını süz
#   tools/device-proofs.sh logcat-clear
#   tools/device-proofs.sh screenshot ad.png           # ekran görüntüsü (dosya yolu)
#   tools/device-proofs.sh install                     # :app:assembleDebug + install -r -t
#
# Ortam: EYTB_SERIAL (varsayılan localhost:5555), ADB (adb), EYTB_WAIT (sn, 12).
set -uo pipefail

ADB=${ADB:-adb}
SERIAL=${EYTB_SERIAL:-localhost:5555}
PKG=${EYTB_PKG:-dev.eytb}
DBG_DIR=/sdcard/Android/data/$PKG/files/debug
STATE=$DBG_DIR/state.json
WAIT=${EYTB_WAIT:-12}
ROOT=$(cd "$(dirname "$0")/.." && pwd)

adbs() { "$ADB" -s "$SERIAL" "$@"; }
bridge() { adbs shell am broadcast -n "$PKG/.debug.DebugBridge" -a dev.eytb.DEBUG "$@" >/dev/null 2>&1; }
state_now() { adbs shell cat "$STATE" 2>/dev/null | tr -d '\r'; }
# Parmak izi: dosyanın **nanosaniye** mtime'ı (`stat -c %y`) + içerik özeti. İçerik aynı olsa
# bile (aynı video/aynı seçim) her yeni yazım mtime'ı değiştirir; ns çözünürlüğü aynı saniye
# içindeki iki yazımı da ayırır. Ölçüm: hızlı yanıtlar (önbellekli op tracks ~0.2 sn) ilk
# denemede "değişmedi" sanılmasın diye `before` **broadcast'ten önce** alınır.
state_stamp() {
    local m
    m=$(adbs shell stat -c '%y' "$STATE" 2>/dev/null | tr -d '\r')
    printf '%s|%s' "$m" "$(state_now | sha256sum 2>/dev/null | awk '{print $1}')"
}

wait_state_change() {
    local before=$1 after t=0
    while [ "$t" -lt $((WAIT * 5)) ]; do
        after=$(state_stamp)
        if [ -n "$after" ] && [ "$after" != "$before" ]; then return 0; fi
        sleep 0.2
        t=$((t + 1))
    done
    return 1
}

cmd=${1:-}; shift 2>/dev/null || true
case "$cmd" in
    state)
        state_now; echo
        ;;
    logcat-clear)
        adbs logcat -c
        ;;
    logs)
        pat=${1:-Eytb}
        adbs logcat -d 2>/dev/null | grep -E "$pat" | grep -v StrictMode | tail -30
        ;;
    screenshot)
        out=${1:-/data/data/com.termux/files/usr/tmp/eytb-shot.png}
        adbs exec-out screencap -p > "$out"
        echo "$out"
        ;;
    ui)
        exec "$ROOT/tools/ui.sh" "$@"
        ;;
    dbg)
        op=${1:-}; shift 2>/dev/null || true
        [ -n "$op" ] || { echo "kullanım: device-proofs.sh dbg <op> [--es k v ...]" >&2; exit 2; }
        before=$(state_stamp)
        bridge --es op "$op" "$@"
        if wait_state_change "$before"; then state_now; echo; else
            echo "(state.json değişmedi; son hali:)" >&2; state_now >&2; echo >&2; exit 1
        fi
        ;;
    tracks)
        video=${1:-}; option=${2:-}
        [ -n "$video" ] || { echo "kullanım: device-proofs.sh tracks <videoId> [option]" >&2; exit 2; }
        extra=()
        [ -n "$option" ] && extra+=(--es option "$option")
        before=$(state_stamp)
        bridge --es op tracks --es video "$video" "${extra[@]}"
        if wait_state_change "$before"; then state_now; echo; else
            echo "tracks zaman aşımı ($video)" >&2; exit 1
        fi
        ;;
    appearance)
        key=${1:-}; value=${2:-}
        [ -n "$key" ] && [ -n "$value" ] || { echo "kullanım: device-proofs.sh appearance <theme|layout|thumb|datasaver> <değer>" >&2; exit 2; }
        before=$(state_stamp)
        bridge --es op appearance "--es" "$key" "$value"
        if wait_state_change "$before"; then state_now; echo; else
            echo "appearance zaman aşımı" >&2; exit 1
        fi
        ;;
    install)
        export ANDROID_HOME=${ANDROID_HOME:-/data/data/com.termux/files/usr/opt/android-sdk}
        (cd "$ROOT" && ./gradlew :app:assembleDebug) >/dev/null
        adbs install -r -t "$ROOT/app/build/outputs/apk/debug/app-debug.apk" | tail -1
        ;;
    ""|-h|--help)
        sed -n '2,24p' "$0" | sed 's/^# \{0,1\}//'
        ;;
    *)
        echo "bilinmeyen komut: $cmd (--help)" >&2; exit 2
        ;;
esac
