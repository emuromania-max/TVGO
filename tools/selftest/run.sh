#!/usr/bin/env bash
#
# Teste JVM pentru logica aplicației (parser HTML/JSON, catalog din assets,
# client HTTP, proxy de fluxuri). Rulează fără emulator și fără Android SDK complet.
#
#   tools/selftest/run.sh
#
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TOOLCHAIN="${TOOLCHAIN:-$HOME/toolchain}"
KOTLIN_HOME="${KOTLIN_HOME:-$TOOLCHAIN/kotlin2}"
JAVA_HOME="${JAVA_HOME:-$TOOLCHAIN/jdk/jdk4py/java-runtime}"
export PATH="$JAVA_HOME/bin:$KOTLIN_HOME/bin:$PATH"
chmod +x "$JAVA_HOME"/bin/* 2>/dev/null || true

SRC="$ROOT/app/src/main/java/com/tvrongo/tv"
OUT="$ROOT/build/selftest"
rm -rf "$OUT"; mkdir -p "$OUT"

"$KOTLIN_HOME/bin/kotlinc" -jvm-target 1.8 -d "$OUT" \
    "$ROOT"/tools/selftest/*.kt \
    "$SRC"/data/*.kt

run() { java -Dfile.encoding=UTF-8 -Dtvro.assets="$ROOT/app/src/main/assets" \
    -cp "$OUT:$KOTLIN_HOME/lib/kotlin-stdlib.jar" "$1"; }

run ParserTestKt
echo
run AssetsTestKt
echo
run ProxyTestKt
