#!/usr/bin/env bash
# tools/assert-emulator.sh — bir adb seri adının GERÇEKTEN emülatör olduğunu kanıtlar.
#
# Neden var (2026-12-16 olayı): `emulator-5554`, `localhost:5555` ve `127.0.0.1:5555`
# aynı fiziksel telefonun (OnePlus PJZ110) üç takma adıydı; emülatör yoktu. Bir ajan
# "emulator-5554" adına güvenerek köprü kurulumu için debug sürümü yükledi ve release'i
# kaldırdı — kullanıcı verisi (profil, PIN, geçmiş, listeler) silindi. Geri alınamaz.
# Bu yüzden emülatör **adla değil özellikle** kanıtlanır: `ro.boot.qemu=1`.
#
# Kullanım: tools/assert-emulator.sh [seri]   (çevre: EYTB_EMU, ADB)
# Çıkış: 0 = emülatör; 1 = değil (stdout'a kısa gerekçe). Her cihaza yalnız getprop atar.
set -euo pipefail
SERIAL=${1:-${EYTB_EMU:-emulator-5554}}
ADB=${ADB:-adb}

fail() { echo "EMÜLATÖR DEĞİL: $*" >&2; exit 1; }

[ -n "$("$ADB" devices | awk -v s="$SERIAL" '$1==s && $2=="device"')" ] || fail "$SERIAL bağlı/değil"

QEMU=$("$ADB" -s "$SERIAL" shell getprop ro.boot.qemu 2>/dev/null | tr -d '\r')
MODEL=$("$ADB" -s "$SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')
SN=$("$ADB" -s "$SERIAL" shell getprop ro.serialno 2>/dev/null | tr -d '\r')

# Emülatörde ro.boot.qemu=1 bulunur; fiziksel cihazda boş. Model/seri numarası yalnız
# gerekçe metninde gösterilir (karar tek alana bağlı kalır; ikinci bir eşik eklmez).
[ "$QEMU" = "1" ] || fail "ro.boot.qemu='$QEMU' (model=$MODEL, ro.serialno=${SN:-boş})"

# Aynı fiziksel cihaz başka takma adlarla da bağlı olabilir: uyarı (hata değil).
OTHERS=$("$ADB" devices | awk 'NR>1 && $2=="device"{print $1}' | grep -v "^$SERIAL$" | tr '\n' ' ')
echo "emülatör: $SERIAL (model=$MODEL qemu=1)${OTHERS:+ — diğer bağlı: $OTHERS}"
