#!/usr/bin/env bash
# Restabilește lanțul de unelte în $HOME/toolchain după un reset de sandbox.
# Toate sursele sunt registre publice (npm / PyPI), vezi README.
#
#   tools/restore-toolchain.sh
#
set -euo pipefail

TOOLCHAIN="${TOOLCHAIN:-$HOME/toolchain}"
mkdir -p "$TOOLCHAIN/android/tools"

echo "==> JDK (jdk4py 21.0.2.1 de pe PyPI)"
curl -sSL -o "$TOOLCHAIN/jdk.whl" \
    "https://files.pythonhosted.org/packages/py3/j/jdk4py/jdk4py-21.0.2.1-0-py3-none-manylinux1_x86_64.whl"
mkdir -p "$TOOLCHAIN/jdk"
python3 -c "import zipfile;zipfile.ZipFile('$TOOLCHAIN/jdk.whl').extractall('$TOOLCHAIN/jdk')"

echo "==> Kotlin 2.0.21 (npm)"
curl -sSL -o "$TOOLCHAIN/kotlin.tgz" \
    "https://registry.npmjs.org/kotlin-compiler/-/kotlin-compiler-2.0.21.tgz"
mkdir -p "$TOOLCHAIN/kotlin2"
tar xzf "$TOOLCHAIN/kotlin.tgz" -C "$TOOLCHAIN/kotlin2" --strip-components=1

echo "==> aapt2 pentru Linux (npm: aaptjs3)"
curl -sSL -o "$TOOLCHAIN/aapt.tgz" \
    "https://registry.npmjs.org/aaptjs3/-/aaptjs3-2.0.2.tgz"
mkdir -p "$TOOLCHAIN/android"
tar xzf "$TOOLCHAIN/aapt.tgz" -C "$TOOLCHAIN/android" --strip-components=1

echo "==> android.jar, d8, ecj, apksigner, cheia de debug (npm: @drxiaozhi/minapk)"
curl -sSL -o "$TOOLCHAIN/min.tgz" \
    "https://registry.npmjs.org/@drxiaozhi/minapk/-/minapk-0.4.0.tgz"
tar xzf "$TOOLCHAIN/min.tgz" -C "$TOOLCHAIN/android" --strip-components=1

# Unele arhive sunt pentru Windows; punem varianta Linux la locul așteptat.
cp "$TOOLCHAIN/android/bin/x64/linux/aapt2" "$TOOLCHAIN/android/aapt2"
for f in android.jar d8.jar apksigner.jar ecj-3.45.0.jar debug.keystore; do
    cp "$TOOLCHAIN/android/tools/$f" "$TOOLCHAIN/android/$f"
done
rm -f "$TOOLCHAIN"/*.whl "$TOOLCHAIN"/*.tgz

chmod +x "$TOOLCHAIN/jdk/jdk4py/java-runtime/bin/"* \
         "$TOOLCHAIN/kotlin2/bin/"* \
         "$TOOLCHAIN/android/aapt2" 2>/dev/null || true

"$TOOLCHAIN/jdk/jdk4py/java-runtime/bin/java" -version 2>&1 | head -1
"$TOOLCHAIN/android/aapt2" version
echo "Gata: $TOOLCHAIN"
