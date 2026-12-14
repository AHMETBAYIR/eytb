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
#   tools/ui.sh dump --text                 # + düz metin düğümleri (başlık/kopya doğrulaması)
#   tools/ui.sh find "Geçmiş"               # çözülen düğümün merkezi → "540 2273"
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

# Köprüye sorar (`op ui`); cevap yoksa boş döner. `text=1` → `--es text true` (ticket 69).
bridge_json() {
    local match="${1:-}" text="${2:-}"
    local cmd="rm -f $UI_FILE; am broadcast -n $PKG/.debug.DebugBridge -a dev.eytb.DEBUG --es op ui"
    [ -n "$match" ] && cmd="$cmd --es match '$match'"
    [ -n "$text" ] && cmd="$cmd --es text true"
    cmd="$cmd >/dev/null; cat $UI_FILE 2>/dev/null"
    adb_ shell "$cmd" 2>/dev/null | tr -d '\r'
}

# uiautomator yedeği: XML → aynı JSON biçimi.
dump_xml_json() {
    adb_ shell uiautomator dump "$XML_FILE" >/dev/null 2>&1
    adb_ shell cat "$XML_FILE" 2>/dev/null | tr -d '\r' | compact_xml
}

error_of() { printf '%s' "$1" | sed -n 's/.*"error":"\([^"]*\)".*/\1/p'; }

# Köprü varsa onu, yoksa uiautomator'ı kullanır. stdout: JSON; exit != 0 → ikisi de olmadı.
# `text=1` modunda bütçe aşılırsa (köprü **kırpmak yerine hata** döner) eylemli düğümlere
# düşülür: "kopya görünüyor mu" sorusu cevaplanamaz ama dokunma yolu çalışmaya devam eder.
read_ui() {
    local match="${1:-}" text="${2:-}" json reason
    json=$(bridge_json "$match" "$text")
    case "$json" in '{"screen"'*) : ;; *) json="" ;; esac
    if [ -z "$json" ]; then
        note "köprü yok (uygulama kapalı ya da eski build) — uiautomator dump'a düşülüyor"
        json=$(dump_xml_json)
        case "$json" in '{"screen"'*) : ;; *) return 1 ;; esac
        [ -n "$match" ] && json=$(filter_json "$json" "$match")
        printf '%s' "$json"
        return 0
    fi
    reason=$(error_of "$json")
    if [ -n "$text" ] && [ -n "$reason" ]; then
        note "--text: $reason — eylemli düğümlere düşülüyor"
        json=$(bridge_json "$match" "") || return 1
        case "$json" in '{"screen"'*) : ;; *) return 1 ;; esac
    fi
    printf '%s' "$json"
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

# ── hangi düğüm? (ticket 67) ────────────────────────────────────────────────
# Cihazda ölçülen kusur: `tap "İçe aktar"` **kart başlığını** (`Liste içe aktar`,
# role=text) tutuyordu — alt metin + ilk eşleşme düğmeyi hiç görmüyordu, içe aktarma
# çalışmıyordu. Çözüm sırası (katlama `--match` ile aynı: diyakritikler yazıldığı gibi,
# yalnız büyük/küçük harf katlanır):
#   1. **tam** etiket eşleşmesi;
#   2. tam eşleşmede **eylemli rol** yeğlenir (button/tab/field/checkbox… düz `text`'e karşı);
#   3. tam eşleşme yoksa **alt metin**;
#   4. aynı derecede iyi iki+ aday → **belirsiz**: çıkış 2, **dokunma yok**.
# Alt metinde rol yeğlemesi **bilerek yok**: "aktar" hem "İçe aktar" düğmesini hem
# "Liste içe aktar" başlığını tutar; hangisi olduğunu tahmin etmek 67'nin ta kendisiydi.
# `wait` yalnız **varlık** sorduğu için `first_node`'u kullanmaya devam eder.
split_nodes() { nodes_of "$1" | sed 's/},{/}\n{/g' | grep -v '^[[:space:]]*$'; }
node_label() { printf '%s' "$1" | sed -n 's/.*"label":"\([^"]*\)".*/\1/p'; }
node_role() { printf '%s' "$1" | sed -n 's/.*"role":"\([^"]*\)".*/\1/p'; }
dedupe_nodes() { awk '!seen[$0]++'; }
actionable() { grep -E '"role":"(button|tab|checkbox|switch|radio|dropdown|field)"' || true; }

# Başarılıysa seçilen düğümü yazar (çıkış 0).
# Belirsizse **mesajı stdout'a** yazar ve çıkış 2: `node=$(resolve_node …)` bir alt kabuk
# olduğu için global değişkenle taşınamaz — mesaj çıktının kendisidir, çağıran stderr'e basar.
resolve_node() {
    local json="$1" q node folded set preferred n labels exact sub
    q=$(printf '%s' "$2" | fold)
    [ -z "$q" ] && return 3
    exact=""
    sub=""
    while IFS= read -r node; do
        [ -z "$node" ] && continue
        folded=$(node_label "$node" | fold)
        [ -z "$folded" ] && continue
        if [ "$folded" = "$q" ]; then
            exact="$exact$node"$'\n'
        elif printf '%s' "$folded" | grep -Fq -- "$q"; then
            sub="$sub$node"$'\n'
        fi
    done <<EOF
$(split_nodes "$json")
EOF
    if [ -n "$exact" ]; then
        set=$(printf '%s' "$exact" | dedupe_nodes)
        preferred=$(printf '%s\n' "$set" | actionable)
        [ -n "$preferred" ] && set=$preferred
    elif [ -n "$sub" ]; then
        set=$(printf '%s' "$sub" | dedupe_nodes)
    else
        return 3
    fi
    n=$(printf '%s\n' "$set" | grep -c .)
    if [ "$n" -ne 1 ]; then
        labels=$(printf '%s\n' "$set" | sed -n 's/.*"label":"\([^"]*\)".*/\1/p' | tr '\n' ',')
        printf 'belirsiz: %s eşleşme: %s\n' "$n" "${labels%,}"
        return 2
    fi
    printf '%s\n' "$set"
}

# Çözümü tek yerde uygular: düğüm `NODE`'a, ağaç `TREE`'ye yazılır.
# **`$(…)` içinde çağrılmaz**: globaller alt kabukta kaybolur (cihazda ısırdı: `TARGET_JSON:
# unbound variable`) ve `exit 2` yalnız alt kabuğu kapatır. Belirsizse çıkış 2 (**dokunma yok**),
# bulunamazsa çıkış 1; ikisinde de çağıran dokunmaya hiç ulaşmaz.
resolve_into() {
    local label="$1" json out rc
    json=$(read_ui "" 1) || die "arayüz okunamadı"
    out=$(resolve_node "$json" "$label")
    rc=$?
    if [ "$rc" = 2 ]; then
        printf '%s\n' "$out" >&2
        note "dokunulmadı (belirsiz hedef: '$label')"
        exit 2
    fi
    if [ "$rc" != 0 ] || [ -z "$out" ]; then die "bulunamadı: $label"; fi
    TREE=$json
    NODE=$out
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
    local match="" text=""
    while [ $# -gt 0 ]; do
        case "$1" in
            --match | -m) match="${2:-}"; shift 2 ;;
            --text | -t) text=1; shift ;;
            *) die "bilinmeyen argüman: $1" ;;
        esac
    done
    local json
    json=$(read_ui "$match" "$text") || die "arayüz okunamadı (köprü ve uiautomator ikisi de boş)"
    printf '%s\n' "$json"
    note "bytes=$(printf '%s' "$json" | wc -c | tr -d ' ') nodes=$(printf '%s' "$json" | grep -o '"label":' | wc -l | tr -d ' ') text=$([ -n "$text" ] && printf on || printf off) steps=$(steps)"
}

cmd_find() {
    [ $# -ge 1 ] || die "kullanım: ui.sh find \"<etiket>\""
    resolve_into "$1"
    centre_of "$NODE" || die "bulunamadı: $1"
    note "found=$(node_label "$NODE") role=$(node_role "$NODE") steps=$(steps)"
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
    # **Klavye çözümden ÖNCE kapanır**: açık klavye düzeni kaydırıyor, koordinat eski ağaçtan
    # hesaplanırsa dokunuş yanlış düğüme gidiyor (cihazda ölçüldü: alan odaklandıktan sonra
    # `tap "İçe aktar"` bölüm **başlığına** düştü — çözüm düğmeyi doğru bulmuştu, adres bayattı).
    ime_open && { dismiss_ime || note "klavye kapanmadı, yine de deneniyor"; }
    resolve_into "$label"
    node=$NODE
    before=$TREE
    centre=$(centre_of "$node") || die "bulunamadı: $label"
    # shellcheck disable=SC2086
    set -- $centre
    cx=$1 cy=$2

    # Klavye açıkken dokunmak **tehlikeli**: hedef klavyenin altında kalırsa dokunuş
    # klavyeye gider ve alanı olmayan bir yere yazabilir. Çözümden **önce** kapatılır ki
    # koordinat, dokunuşun gerçekten gideceği düzenden hesaplansın.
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
    ime_open && { dismiss_ime || die "klavye kapanmadı, yazılmadı"; }
    resolve_into "$label"
    node=$NODE
    centre=$(centre_of "$node") || die "bulunamadı: $label"
    # shellcheck disable=SC2086
    set -- $centre
    cx=$1 cy=$2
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

# Kütüphane modu: fonksiyonlar kaynak olarak yüklenip **cihazsız** test edilsin
# (`tools/ui.test.sh` — çözüm sırası orada kanıtlanıyor). Normal çağrıda değişen yok.
if [ -n "${EYTB_UI_LIB:-}" ]; then
    return 0 2>/dev/null || exit 0
fi

case "${1:-}" in
    dump) shift; cmd_dump "$@" ;;
    find) shift; cmd_find "$@" ;;
    wait) shift; cmd_wait "$@" ;;
    tap) shift; cmd_tap "$@" ;;
    text) shift; cmd_text "$@" ;;
    *)
        cat >&2 <<'USAGE'
tools/ui.sh — etiketle sürülen arayüz (koordinat tahmini yok)

  ui.sh dump [--text] [--match X]   ekranın kompakt düğüm listesi (JSON)
  ui.sh find "<etiket>"             çözülen düğümün merkezi ("x y")
  ui.sh wait "<etiket>" [secs]      görünene kadar bekle (sabit uyku yok)
  ui.sh tap "<etiket>"              dokun + ekranın değiştiğini doğrula
  ui.sh text "<etiket>" "<metin>"    alanı odakla, klavyeyi kapat, yaz

  Çözüm sırası: tam eşleşme → tam eşleşmede eylemli rol (button/tab/field) → alt metin.
  İki+ eşit aday → `belirsiz: N eşleşme: ...`, **çıkış 2**, dokunma yok.
  Eşleşme: Türkçe katlamalı (İ/ı/I→i), diyakritikler yazıldığı gibi; büyük/küçük harf duyarsız.
  --text: düz metin düğümleri de (`role:text`) — başlık/kopya doğrulaması (≤3500 B, kırpma yok).
  Veri kaynağı: önce `op ui` (Compose semantik ağacı, ~1 KB), yoksa uiautomator dump.
  Cihaz: EYTB_SERIAL (varsayılan localhost:5555), ADB, EYTB_PKG ile değişir.
USAGE
        exit 2 ;;
esac
