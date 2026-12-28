#!/data/data/com.termux/files/usr/bin/bash
# eytb — Termux/Bionic icin test JVM'i sarmalayicisi (2026-12-27).
#
# Robolectric 4.18'in librobolectric-nativeruntime.so kutuphanesi glibc'ye bagli
# (libdl.so.2, libpthread.so.0, libc.so.6...); Termux'un Bionic JDK'si bunu dlopen edemez.
# Gradle Termux JDK'siyla kosar; yalniz birim test JVM'i bu sarmalayiciyla Arch/glibc JDK 21
# uzerinden calisir (varsa; CI/desktop glibc JDK'sinda kullanilmaz).
set -euo pipefail
unset LD_PRELOAD
export TMPDIR="${TMPDIR:-$HOME/.tmp}"
unset TMP TEMP
ARCH="${EYTB_GLIBC_ARCH:-$HOME/Apps/glibc/arch}"
JDK="${EYTB_GLIBC_JDK:-$ARCH/usr/lib/jvm/java-21-openjdk}"
GLIBC_LIB="${EYTB_GLIBC_LIB:-${PREFIX:-/data/data/com.termux/files/usr}/glibc/lib}"
LOADER="$GLIBC_LIB/ld-linux-aarch64.so.1"
JAVA="$JDK/bin/java"
if [ ! -x "$JAVA" ] || [ ! -x "$LOADER" ]; then
  echo "eytb: glibc JDK 21 bulunamadi (JDK=$JDK, loader=$LOADER)" >&2
  exit 127
fi
exec "$LOADER" --library-path "$GLIBC_LIB:$JDK/lib:$JDK/lib/server" "$JAVA" "$@"
