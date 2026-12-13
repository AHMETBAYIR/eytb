#!/usr/bin/env bash
# Flow kaynağını eytb ağacına kopyalar: başlık + paket adı + `ui.*` içe aktarımları.
# Kullanım: tools/copyflow.sh <flow-göreli-yol> [<hedef-göreli-yol>]
# Örnek:    tools/copyflow.sh ui/components/shared/FlowSwitch.kt
#
# Yalnızca mekanik dönüşümü yapar. Flow'un `data/`, `player/`, `R.string` gibi
# bağımlılıkları **bilerek** çevrilmez: derleyici onları hata olarak gösterir ve
# dikiş orada elle yazılır (tek yol, sessizce yanlış çeviri olmasın).
set -euo pipefail

FLOW="${FLOW_ROOT:-/data/data/com.termux/files/home/Projects/eytb/references/flow/app/src/main/java/io/github/aedev/flow}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC_REL="$1"
DST_REL="${2:-$SRC_REL}"
SRC="$FLOW/$SRC_REL"
DST="$ROOT/app/src/main/kotlin/dev/eytb/ui/flow/$DST_REL"

[ -f "$SRC" ] || { echo "yok: $SRC" >&2; exit 1; }
mkdir -p "$(dirname "$DST")"

{
  printf '/*\n'
  printf ' * Kaynak: Flow (GPL-3.0), %s\n' "$SRC_REL"
  printf ' * eytb\x27ye uyarlanmıştır: paket adı, veri modeli, özellik çıkarımı.\n'
  printf ' * eytb GPL-3.0-or-later. Ayrıntı: docs/ATTRIBUTION.md\n'
  printf ' */\n'
  sed -e 's|^package io\.github\.aedev\.flow\.ui\.|package dev.eytb.ui.flow.ui.|' \
      -e 's|^import io\.github\.aedev\.flow\.ui\.|import dev.eytb.ui.flow.ui.|' \
      "$SRC"
} > "$DST"

printf '%6d satır  %s  ->  %s\n' "$(wc -l < "$DST")" "$SRC_REL" "$DST_REL"
