#!/usr/bin/env bash
# tools/install-hooks.sh — .githooks/ altındaki kancaları kurar. Idempotent:
# iki kez koşunca durum aynıdır, ikinci koşu "değişiklik yok" der.
#
# Neden betik: `core.hooksPath` her klonda elle kurulur ve unutulursa kapı sessizce
# yok olur (commit kırmızı ağaçtan geçer). Tek komut: tools/install-hooks.sh
#
# Çıkış: 0 kuruldu/zaten kurulu · 65 ortam hatası (git deposu değil, .githooks yok).

set -u -o pipefail

root=$(git rev-parse --show-toplevel 2>/dev/null) || {
    printf 'HATA: git deposu değil (git rev-parse --show-toplevel başarısız).\n' >&2
    exit 65
}
cd "$root" || exit 65

[ -d .githooks ] || {
    printf 'HATA: .githooks/ yok: %s\n' "$root" >&2
    exit 65
}

changed=""
for h in .githooks/*; do
    [ -f "$h" ] || continue
    [ "$h" = ".githooks/README.md" ] && continue
    if [ ! -x "$h" ]; then
        chmod +x "$h" && changed="$changed $(basename "$h")"
    fi
done

current=$(git config --get core.hooksPath 2>/dev/null || true)
if [ "$current" = ".githooks" ]; then
    printf 'core.hooksPath zaten ".githooks" — değişiklik yok.\n'
else
    [ -n "$current" ] && printf 'eski core.hooksPath="%s" üzerine yazılıyor.\n' "$current"
    git config core.hooksPath .githooks || {
        printf 'HATA: git config core.hooksPath yazılamadı.\n' >&2
        exit 65
    }
    printf 'core.hooksPath = ".githooks" (yazıldı).\n'
fi

[ -n "$changed" ] && printf 'çalıştırma izni verildi:%s\n' "$changed"
printf 'kurulu kancalar: %s\n' "$(ls .githooks | tr '\n' ' ')"
printf 'doğrula: git config core.hooksPath  ·  atlamak için: SKIP_GATE=1 git commit ...\n'
exit 0
