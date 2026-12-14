#!/usr/bin/env bash
# eytb — ajan dosya kilidi (advisory lease + flock).
#
# Neden: birden çok ajan aynı ağaçta yazıyor ve hub dosyaları (AppContainer.kt)
# neredeyse her ticket'ta dokunuluyor. Kilit *uyarı* verir: sahibi belli, süresi
# belli, bayat kilit devralınabilir. Zorlayıcı değildir — bir ajan kilidi sorup
# yazmayı unutursa kimse onu durdurmaz (bkz. docs/research/agent-concurrency.md §D).
#
# Bağımlılık: coreutils + flock (util-linux). Kilitler .git/eytb-locks içinde
# tutulur; çalışma ağacına ve commit'e girmez.
#
# Kullanım:
#   tools/locks.sh acquire <yol> --owner <ajan> [--purpose "..."] [--ttl sn]
#   tools/locks.sh release <yol> --owner <ajan> [--force]
#   tools/locks.sh status  <yol>            # 0 = boş, 2 = tutuluyor
#   tools/locks.sh list
#
# Çıkış kodları: 0 başarı · 2 kilit dolu/yabancı sahip · 64 kullanım hatası ·
#                65 ortam hatası (git yok vb.)

set -u -o pipefail

TTL_DEFAULT=10800          # 3 saat: bir ajan turu bundan uzun sürmemeli
GUARD_WAIT=5               # flock bekleme (sn)

usage() {
    sed -n '3,25p' "$0" | sed 's/^# \{0,1\}//' >&2
    exit 64
}

die() { printf '%s\n' "$*" >&2; exit 64; }

now() { date +%s; }

lock_dir() {
    local root
    root=$(git rev-parse --show-toplevel 2>/dev/null) || die "git deposu değil (git rev-parse başarısız)"
    printf '%s/.git/eytb-locks\n' "$root"
}

# Yolu doğrular. **Ana kabukta** çağrılmalı: `$(...)` içinde `die` yalnız alt kabuğu
# öldürür, komut boş döner ve ardından yazma boş yola gider (bir kez oldu: kök dizinde
# `.guard` dosyası sızdı).
validate_path() {
    local path=$1
    [ -n "$path" ] || die "yol boş"
    case $path in
        /*) die "mutlak yol verilmez: $path" ;;
    esac
    case $path in
        *..*) die "'..' içeren yol verilmez: $path" ;;
    esac
    case $path in
        *[!A-Za-z0-9._/-]*) die "yolda izin verilmeyen karakter var: $path" ;;
    esac
}

# Yolu kilit dosyası adına çevirir. Önce `validate_path` çağrılmış olmalı.
lock_file() {
    local path=$1
    printf '%s/%s.lock\n' "$(lock_dir)" "$(printf '%s' "$path" | tr '/' '_')"
}

# Kilit dizinini hazırlar ve yolunu basar.
prepare_dir() {
    local dir; dir=$(lock_dir)
    mkdir -p "$dir" || exit 65
    printf '%s\n' "$dir"
}

field() { sed -n "s/^$1=//p" "$2" | head -1; }

# Kilit dosyasını oku; sahibi varsa insan okunur tek satır basar.
describe() {
    local f=$1 owner purpose started ttl age
    owner=$(field owner "$f"); purpose=$(field purpose "$f")
    started=$(field started_epoch "$f"); ttl=$(field ttl "$f")
    if [ -z "$started" ]; then
        printf 'owner=%s (bozuk kilit dosyası)' "${owner:-?}"
        return
    fi
    age=$(( $(now) - started ))
    printf 'owner=%s age=%ss ttl=%ss%s' "$owner" "$age" "$ttl" \
        "$( [ -n "$purpose" ] && printf ' purpose=%s' "$purpose" )"
    [ "$age" -ge "$ttl" ] && printf ' BAYAT'
}

is_stale() {
    local f=$1 started ttl
    started=$(field started_epoch "$f"); ttl=$(field ttl "$f")
    # started ya da ttl okunamıyorsa kilit bozulmuştur: bayat say.
    [ -z "$started" ] && return 0
    [ -z "$ttl" ] && ttl=$TTL_DEFAULT
    [ $(( $(now) - started )) -ge "$ttl" ]
}

cmd_acquire() {
    local path=${1:?}; shift || true
    local owner="" purpose="" ttl=$TTL_DEFAULT
    while [ $# -gt 0 ]; do
        case $1 in
            --owner) owner=${2:?}; shift 2 ;;
            --purpose) purpose=${2:?}; shift 2 ;;
            --ttl) ttl=${2:?}; shift 2 ;;
            *) die "bilinmeyen argüman: $1" ;;
        esac
    done
    [ -n "$owner" ] || die "acquire: --owner <ajan> zorunlu"
    case $ttl in ''|*[!0-9]*) die "--ttl sayı olmalı: $ttl" ;; esac
    validate_path "$path"

    local f dir; dir=$(prepare_dir); f=$(lock_file "$path")
    [ -n "$f" ] || { printf 'kilit dosyası adı üretilemedi: %s\n' "$path" >&2; exit 65; }

    # Okuma-yazma yarışını flock ile kapat: aynı anda acquire eden iki ajan
    # ikisi de "boş" görmesin.
    exec 9>"$dir/.guard" || exit 65
    flock -w "$GUARD_WAIT" 9 || { printf 'kilitleyici alınamadı: %s\n' "$dir/.guard" >&2; exit 65; }

    if [ -e "$f" ]; then
        if is_stale "$f"; then
            printf 'BAYAT kilit devralındı: %s (%s)\n' "$path" "$(describe "$f")" >&2
        else
            printf 'KİLİTLİ: %s — %s\n' "$path" "$(describe "$f")" >&2
            printf 'Yapılacak: yazacak dosyayı değiştir, ya da bu ajan için worktree izolasyonu iste.\n' >&2
            exit 2
        fi
    fi

    {
        printf 'owner=%s\n' "$owner"
        printf 'purpose=%s\n' "$purpose"
        printf 'path=%s\n' "$path"
        printf 'host=%s\n' "$(hostname 2>/dev/null || printf '?')"
        printf 'pid=%s\n' "$$"
        printf 'started_epoch=%s\n' "$(now)"
        printf 'started_human=%s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
        printf 'ttl=%s\n' "$ttl"
    } > "$f"

    printf 'ALINDI: %s (%s, ttl=%ss)\n' "$path" "$owner" "$ttl"
    exec 9>&-
}

cmd_release() {
    local path=${1:?}; shift || true
    local owner="" force=0
    while [ $# -gt 0 ]; do
        case $1 in
            --owner) owner=${2:?}; shift 2 ;;
            --force) force=1; shift ;;
            *) die "bilinmeyen argüman: $1" ;;
        esac
    done
    validate_path "$path"
    local f; f=$(lock_file "$path")
    [ -e "$f" ] || { printf 'kilit yok: %s\n' "$path"; return 0; }

    local holder; holder=$(field owner "$f")
    if [ "$force" -ne 1 ] && [ "$owner" != "$holder" ]; then
        printf 'REDDEDİLDİ: %s kilidi %s adına; sen "%s"sin (--force ile zorlayabilirsin)\n' \
            "$path" "${holder:-?}" "${owner:-<boş>}" >&2
        exit 2
    fi
    rm -f "$f"
    printf 'BIRAKILDI: %s (owner=%s)\n' "$path" "${holder:-?}"
}

cmd_status() {
    local path=${1:?}
    validate_path "$path"
    local f; f=$(lock_file "$path")
    if [ ! -e "$f" ]; then printf 'BOŞ: %s\n' "$path"; return 0; fi
    printf 'KİLİTLİ: %s — %s\n' "$path" "$(describe "$f")"
    exit 2
}

cmd_list() {
    local dir; dir=$(lock_dir)
    [ -d "$dir" ] || { printf 'kilit yok (%s)\n' "$dir"; return 0; }
    local f any=0
    for f in "$dir"/*.lock; do
        [ -e "$f" ] || continue
        any=1
        printf '%-40s %s\n' "$(basename "$f" .lock | tr '_' '/')" "$(describe "$f")"
    done
    [ "$any" -eq 1 ] || printf 'kilit yok\n'
}

[ $# -ge 1 ] || usage
cmd=$1; shift
case $cmd in
    acquire) [ $# -ge 1 ] || usage; cmd_acquire "$@" ;;
    release) [ $# -ge 1 ] || usage; cmd_release "$@" ;;
    status)  [ $# -ge 1 ] || usage; cmd_status "$@" ;;
    list)    cmd_list ;;
    -h|--help|help) usage ;;
    *) printf 'bilinmeyen komut: %s\n' "$cmd" >&2; usage ;;
esac
