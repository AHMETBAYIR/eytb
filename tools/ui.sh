#!/usr/bin/env bash
# tools/ui.sh — arayüzü **etiketle** sürer; koordinat tahmini yok (ticket 62).
#
# Neden var: 40 px'lik bir tahmin "İndirilenler" yerine "Ara"yı açtı, bir kaydırma klavyeye
# karakter yazdı, iki BACK uygulamayı kapattı (docs/research/agent-ui-testing.md §5).
# Bu betik üç kuralı zorunlu kılar: (1) hedef **etikettir**, koordinat değil; (2) tıklama
# sonrası **durum değişimi doğrulanır** ("dokundum, olmuştur" kanıt değildir); (3) sabit
# uyku yok — koşul beklenir.
#
# Kullanım (6 satır — tools/README.md ile aynı):
#   tools/ui.sh dump                        # ekranın kompakt düğüm listesi (JSON)
#   tools/ui.sh dump --match "indir"        # yalnız eşleşen düğümler (Türkçe katlamalı)
#   tools/ui.sh find "Geçmiş"               # ilk eşleşmenin merkezi → "540 2273"
#   tools/ui.sh wait "Henüz indirme yok" 10  # görünene kadar bekle; yoksa çıkış 1
#   tools/ui.sh tap "İndirilenler"           # dokun + ekranın değiştiğini doğrula
#   tools/ui.sh text "Ara" "kedi"            # alanı odakla, klavyeyi kapat, yaz
#
# Veri kaynağı **önce uygulamanın kendi köprüsü** (`op ui`, ~1 KB): Compose semantik ağacı,
# uiautomator dump'ından 28× küçük ve 24× hızlı. Köprü yoksa (eski build / uygulama kapalı)
# `uiautomator dump`'a düşer — aynı JSON biçimini `awk` ile üretir. Yalnız `adb` + coreutils.
set -u
export LC_ALL=C

ADB=${ADB:-adb}
SERIAL=${EYTB_SERIAL:-localhost:5555}
PKG=${EYTB_PKG:-dev.eytb}
DBG_DIR=/sdcard/Android/data/$PKG/files/debug
UI_FILE=$DBG_DIR/ui.json
XML_FILE=/sdcard/window_dump_ui.xml

STEPS_FILE=${TMPDIR:-/tmp}/.eytb-ui-steps.$$
: >"$STEPS_FILE" 2>/dev/null || STEPS_FILE=""
trap '[ -n "$STEPS_FILE" ] && rm -f "$STEPS_FILE"' EXIT

steps() { [ -n "$STEPS_FILE" ] && wc -l <"$STEPS_FILE" | tr -d ' ' || printf 0; }

die() { printf '%s\n' "$*" >&2; exit 1; }
note() { printf '%s\n' "$*" >&2; }

# Adb çağrıları sayılır: bir komutun kaç adım sürdüğü **ölçülü** olsun (`steps=N`).
# `read_ui` alt kabukta koştuğu için sayaç dosyada tutuluyor, değişkende değil.
adb_() {
    [ -n "$STEPS_FILE" ] && printf 'x\n' >>"$STEPS_FILE"
    "$ADB" -s "$SERIAL" "$@"
}

# Türkçe katlama — köprüdeki `TurkishFold`'un kabuk karşılığı: İ/I/ı→i, Ç→ç, Ğ→ğ, Ö→ö,
# Ş→ş, Ü→ü, sonra yalnız ASCII harfler küçültülür (`tr` bayt düzeyinde, LC_ALL=C).
# `--es match` köprüye **ham etiketle** gider (köprü kendi katlamasını yapar); bu fonksiyon
# yalnız uiautomator yedeği ve teşhis çıktısı için.
fold() {
    sed -e 's/İ/i/g' -e 's/I/i/g' -e 's/ı/i/g' -e 's/Ç/ç/g' -e 's/Ğ/ğ/g' \
        -e 's/Ö/ö/g' -e 's/Ş/ş/g' -e 's/Ü/ü/g' -e 's/Â/a/g' -e 's/Î/i/g' -e 's/Û/u/g' |
        tr 'A-Z' 'a-z'
}

# ── uiautomator yedeği: XML → aynı JSON biçimi ────────────────────────────────
# Kural (agent-ui-testing.md §2): metin tıklanabilir düğümde değildir; **en küçük kapsayan
# clickable ata**nın kutusu kullanılır. Bu yüzden derinlik yığını tutulur.
compact_xml() {
    sed -e 's/<node/\n<node/g' -e 's#</node>#\n</node>#g' | awk '
    function attr(s, name,   v) {
        if (match(s, name "=\"[^\"]*\"")) {
            v = substr(s, RSTART + length(name) + 2, RLENGTH - length(name) - 3)
            return v
        }
        return ""
    }
    function box(b,   a) {
        gsub(/[][ ]/, " ", b)
        split(b, a, ",")
        return a[1] "," a[2] "," a[3] "," a[4]
    }
    BEGIN { printf "{\"screen\":\"-\",\"nodes\":["; count = 0; depth = 0 }
    /^<node/ {
        depth++
        label = attr($0, "content-desc"); if (label == "") label = attr($0, "text")
        clickable = attr($0, "clickable")
        cls = attr($0, "class")
        bounds = box(attr($0, "bounds"))
        if (clickable == "true") { stack[depth] = bounds; for (d = depth + 1; d < 200; d++) stack[d] = "" }
        if (label != "") {
            role = (clickable == "true") ? "button" : ((cls ~ /EditText/) ? "field" : "text")
            target = bounds
            if (clickable != "true") { for (d = depth; d > 0; d--) if (stack[d] != "") { target = stack[d]; break } }
            if (count > 0) printf ","
            printf "{\"label\":\"%s\",\"role\":\"%s\",\"bounds\":[%s]}", label, role, target
            count++
        }
        next
    }
    /^<\/node/ { stack[depth] = ""; depth--; next }
    END { printf "]}" }'
}

# Köprü varsa onu, yoksa uiautomator'ı kullanır. stdout: JSON; exit != 0 → ikisi de olmadı.
read_ui() {
    local match="${1:-}" json
    local cmd="rm -f $UI_FILE; am broadcast -n $PKG/.debug.DebugBridge -a dev.eytb.DEBUG --es op ui"
    [ -n "$match" ] && cmd="$cmd --es match '$match'"
    cmd="$cmd >/dev/null; cat $UI_FILE 2>/dev/null"
    json=$(adb_ shell "$cmd" 2>/dev/null | tr -d '\r')
    case "$json" in
        '{"screen"'*) printf '%s' "$json"; return 0 ;;
    esac
    note "köprü yok (uygulama kapalı ya da eski build) — uiautomator dump'a düşülüyor"
    adb_ shell uiautomator dump "$XML_FILE" >/dev/null 2>&1
    json=$(adb_ shell cat "$XML_FILE" 2>/dev/null | tr -d '\r' | compact_xml)
    case "$json" in
        '{"screen"'*) [ -n "$match" ] && json=$(filter_json "$json" "$match"); printf '%s' "$json"; return 0 ;;
    esac
    return 1
}

# Yedek yol için kabuk tarafı süzgeç: düğüm nesnelerini ayır, katlanmış etiketi ara.
filter_json() {
    printf '%s' "$1" | sed 's/},{/}\n{/g' | while IFS= read -r line; do
        label=$(printf '%s' "$line" | sed -n 's/.*"label":"\([^"]*\)".*/\1/p')
        [ -z "$label" ] && continue
        if printf '%s' "$label" | fold | grep -Fq -- "$(printf '%s' "$2" | fold)"; then
            printf '%s\n' "$line"
        fi
    done | { first=$(head -1); printf '{"screen":"-","nodes":[%s]}' "$first"; }
}

nodes_of() { printf '%s' "$1" | sed -e 's/^.*"nodes":\[//' -e 's/\]}$//'; }
screen_of() { printf '%s' "$1" | sed -n 's/.*"screen":"\([^"]*\)".*/\1/p' | head -1; }

# İlk düğüm nesnesi. Boş düğüm listesi → exit 1 ("bulunamadı" kararını çağıran verir).
first_node() {
    local nodes
    nodes=$(nodes_of "$1")
    [ -z "$nodes" ] && return 1
    printf '%s' "$nodes" | sed 's/},{/}\n{/g' | head -1
}

# Düğümün merkezini **ekran** koordinatı olarak yazar: "cx cy".
centre_of() {
    local bounds
    bounds=$(printf '%s' "$1" | sed -n 's/.*"bounds":\[\([0-9]*\),\([0-9]*\),\([0-9]*\),\([0-9]*\)\].*/\1 \2 \3 \4/p')
    [ -z "$bounds" ] && return 1
    # shellcheck disable=SC2086
    set -- $bounds
    printf '%s %s\n' "$(( ($1 + $3) / 2 ))" "$(( ($2 + $4) / 2 ))"
}

ime_open() {
    # Klavye açık mı: `dumpsys input_method` (bayt süzgeci; tam çıktı ~90 KB, ajan görmez).
    adb_ shell dumpsys input_method 2>/dev/null | grep -q 'mInputShown=true'
}

# **Odak bizde mi?** Köprü, uygulama arka plandayken de semantik ağacını okur (Compose
# ağacı duruyor); o hâlde `find` çalışır ama `input tap` **başka** uygulamaya gider. Cihazda
# yaşandı: ağaç `profiller` diyordu, odak Termux'taydı, dokunuş hiçbir yere gitmedi. Bu yüzden
# dokunmadan önce odak sorulur; değilse **dokunulmaz**.
app_focused() {
    adb_ shell dumpsys window 2>/dev/null | grep -m1 'mCurrentFocus' | grep -q "$PKG/"
}

# Odak bizde değilse **tek** meşru düzeltme: açık bildirim gölgesini kapatmak (cihazda
# oldu: gölge odağı almıştı, ağaç "profiller" diyordu). Gölge de değilse dokunulmaz.
refocus_app() {
    app_focused && return 0
    if adb_ shell dumpsys window 2>/dev/null | grep -m1 'mCurrentFocus' | grep -q 'NotificationShade'; then
        note "bildirim gölgesi açık — kapatılıyor"
        adb_ shell cmd statusbar collapse >/dev/null 2>&1
        for _ in 1 2 3 4 5; do
            app_focused && return 0
            sleep 0.2
        done
    fi
    return 1
}

dismiss_ime() {
    note "IME açık — yazmadan önce kapatılıyor (tek BACK; ikincisi uygulamayı kapatır)"
    adb_ shell input keyevent 4 >/dev/null 2>&1 || true
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        ime_open || return 0
        sleep 0.2
    done
    adb_ shell input keyevent 111 >/dev/null 2>&1 || true
    for _ in 1 2 3 4 5; do
        ime_open || return 0
        sleep 0.2
    done
    note "IME kapanmadı"
    return 1
}

# ── komutlar ─────────────────────────────────────────────────────────────────
cmd_dump() {
    local match=""
    while [ $# -gt 0 ]; do
        case "$1" in
            --match | -m) match="${2:-}"; shift 2 ;;
            *) die "bilinmeyen argüman: $1" ;;
        esac
    done
    local json
    json=$(read_ui "$match") || die "arayüz okunamadı (köprü ve uiautomator ikisi de boş)"
    printf '%s\n' "$json"
    note "bytes=$(printf '%s' "$json" | wc -c | tr -d ' ') nodes=$(printf '%s' "$json" | grep -o '"label":' | wc -l | tr -d ' ') steps=$(steps)"
}

cmd_find() {
    [ $# -ge 1 ] || die "kullanım: ui.sh find \"<etiket>\""
    local json node
    json=$(read_ui "$1") || die "arayüz okunamadı"
    node=$(first_node "$json") || die "bulunamadı: $1"
    centre_of "$node" || die "bulunamadı: $1"
    note "found=$(printf '%s' "$node" | sed -n 's/.*"label":"\([^"]*\)".*/\1/p') role=$(printf '%s' "$node" | sed -n 's/.*"role":"\([^"]*\)".*/\1/p') steps=$(steps)"
}

cmd_wait() {
    [ $# -ge 1 ] || die "kullanım: ui.sh wait \"<etiket>\" [saniye]"
    local label="$1" secs="${2:-10}" try=0 max=$(( ${2:-10} * 5 ))
    while [ "$try" -le "$max" ]; do
        if json=$(read_ui "$label") && first_node "$json" >/dev/null; then
            printf "ok: '%s' görünür (try %s)\n" "$label" "$try"
            note "steps=$(steps)"
            return 0
        fi
        try=$((try + 1))
        sleep 0.2
    done
    die "bulunamadı: $label ($secs s)"
}

cmd_tap() {
    [ $# -ge 1 ] || die "kullanım: ui.sh tap \"<etiket>\""
    local label="$1" before after node centre cx cy ok=0
    before=$(read_ui) || die "arayüz okunamadı"
    node=$(first_node "$(read_ui "$label")") || die "bulunamadı: $label"
    centre=$(centre_of "$node") || die "bulunamadı: $label"
    # shellcheck disable=SC2086
    set -- $centre
    cx=$1 cy=$2

    # Klavye açıkken dokunmak **tehlikeli**: hedef klavyenin altında kalırsa dokunuş
    # klavyeye gider ve alanı olmayan bir yere yazabilir. Önce klavye kapatılır.
    ime_open && { dismiss_ime || note "klavye kapanmadı, yine de deneniyor"; }
    app_focused || refocus_app || die "uygulama önde değil (tap yapılmadı): $PKG"

    adb_ shell input tap "$cx" "$cy" >/dev/null 2>&1
    for _ in 1 2 3 4 5 6; do
        sleep 0.3
        after=$(read_ui) || continue
        if [ "$(printf '%s' "$after" | cksum)" != "$(printf '%s' "$before" | cksum)" ]; then
            ok=1
            break
        fi
    done
    local screen
    screen=$(screen_of "$after")
    printf "tap '%s' at (%s %s) -> %s\n" "$label" "$cx" "$cy" \
        "$([ "$ok" = 1 ] && printf 'state changed (screen=%s)' "$screen" || printf 'FAIL: state unchanged')"
    note "node=$(printf '%s' "$node") steps=$(steps)"
    [ "$ok" = 1 ] || exit 1
}

cmd_text() {
    [ $# -ge 2 ] || die "kullanım: ui.sh text \"<etiket>\" \"<metin>\""
    local label="$1" value="$2" node centre cx cy
    node=$(first_node "$(read_ui "$label")") || die "bulunamadı: $label"
    centre=$(centre_of "$node") || die "bulunamadı: $label"
    # shellcheck disable=SC2086
    set -- $centre
    cx=$1 cy=$2
    ime_open && { dismiss_ime || die "klavye kapanmadı, yazılmadı"; }
    app_focused || refocus_app || die "uygulama önde değil (yazılmadı): $PKG"
    adb_ shell input tap "$cx" "$cy" >/dev/null 2>&1
    # Odak = klavye açıldı; sabit uyku yerine koşul (en çok 2 s).
    for _ in 1 2 3 4 5 6 7 8 9 10; do
        ime_open && break
        sleep 0.2
    done
    # `input text` boşluğu `%s` ister; `"` ve `'` kabuk tarafında kaçırılır.
    local escaped
    escaped=$(printf '%s' "$value" | sed -e 's/ /%s/g')
    adb_ shell input text "$escaped" >/dev/null 2>&1
    local after typed
    after=$(read_ui "$value") || true
    typed=$(first_node "$after" 2>/dev/null || true)
    printf "text '%s' -> alan (%s %s) %s\n" "$value" "$cx" "$cy" \
        "$([ -n "$typed" ] && printf 'yazıldı (okundu)' || printf 'yazıldı (doğrulanamadı: alan dump edilemedi)')"
    note "steps=$(steps)"
}

case "${1:-}" in
    dump) shift; cmd_dump "$@" ;;
    find) shift; cmd_find "$@" ;;
    wait) shift; cmd_wait "$@" ;;
    tap) shift; cmd_tap "$@" ;;
    text) shift; cmd_text "$@" ;;
    *)
        cat >&2 <<'USAGE'
tools/ui.sh — etiketle sürülen arayüz (koordinat tahmini yok)

  ui.sh dump [--match X]         ekranın kompakt düğüm listesi (JSON)
  ui.sh find "<etiket>"          ilk eşleşmenin merkezi ("x y")
  ui.sh wait "<etiket>" [secs]   görünene kadar bekle (sabit uyku yok)
  ui.sh tap "<etiket>"           dokun + ekranın değiştiğini doğrula
  ui.sh text "<etiket>" "<metin>" alanı odakla, klavyeyi kapat, yaz

  Eşleşme: Türkçe katlamalı, büyük/küçük harf duyarsız **alt metin**.
  Veri kaynağı: önce `op ui` (Compose semantik ağacı, ~1 KB), yoksa uiautomator dump.
  Cihaz: EYTB_SERIAL (varsayılan localhost:5555), ADB, EYTB_PKG ile değişir.
USAGE
        exit 2 ;;
esac
