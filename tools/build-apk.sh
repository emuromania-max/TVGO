#!/usr/bin/env bash
#
# Construiește APK-ul TVRON GO TV fără Gradle și fără Android SDK.
#
# Lanțul de unelte (toate descărcabile din registre publice, vezi README):
#   aapt2  -> compilează resursele și le leagă în APK-ul de bază + generează R.java
#   ecj    -> compilează R.java (avem doar un JRE, nu un JDK complet)
#   kotlinc-> compilează codul Kotlin
#   d8     -> transformă .class în classes.dex
#   apksigner -> semnează APK-ul cu cheia de debug
#
# Utilizare:
#   tools/build-apk.sh                # construiește dist/TVRON-GO-TV-debug.apk
#   tools/build-apk.sh --release      # încearcă și alinierea + verificarea
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# ---------------------------------------------------------------- toolchain
TOOLCHAIN="${TOOLCHAIN:-$HOME/toolchain}"
JAVA_HOME="${JAVA_HOME:-$TOOLCHAIN/jdk/jdk4py/java-runtime}"
KOTLIN_HOME="${KOTLIN_HOME:-$TOOLCHAIN/kotlin2}"
ANDROID_TOOLS="${ANDROID_TOOLS:-$TOOLCHAIN/android}"

AAPT2="$ANDROID_TOOLS/aapt2"
ANDROID_JAR="$ANDROID_TOOLS/android.jar"
D8_JAR="$ANDROID_TOOLS/d8.jar"
APKSIGNER_JAR="$ANDROID_TOOLS/apksigner.jar"
ECJ_JAR="$ANDROID_TOOLS/ecj-3.45.0.jar"
KEYSTORE="$ANDROID_TOOLS/debug.keystore"

JAVA="$JAVA_HOME/bin/java"
KOTLINC="$KOTLIN_HOME/bin/kotlinc"

for tool in "$AAPT2" "$ANDROID_JAR" "$D8_JAR" "$APKSIGNER_JAR" "$ECJ_JAR" "$KEYSTORE" "$JAVA" "$KOTLINC"; do
    if [[ ! -e "$tool" ]]; then
        echo "Lipsește unealta: $tool" >&2
        echo "Vezi README.md, secțiunea „Compilare”." >&2
        exit 1
    fi
done
chmod +x "$JAVA_HOME"/bin/* 2>/dev/null || true
export PATH="$JAVA_HOME/bin:$KOTLIN_HOME/bin:$PATH"

MIN_SDK=24
TARGET_SDK=34
VERSION_CODE=1
VERSION_NAME="1.0"
PACKAGE="com.tvrongo.tv"

BUILD="$ROOT/build"
DIST="$ROOT/dist"
GEN="$BUILD/gen"
KOTLIN_OUT="$BUILD/kotlin-classes"
R_OUT="$BUILD/r-classes"
DEX_OUT="$BUILD/dex"
APK_UNSIGNED="$BUILD/base-unsigned.apk"
APK="$DIST/TVRON-GO-TV-debug.apk"

# Distrugem doar directorul temporar de build, nu tot dist/: în dist/ pot sta
# și alte APK-uri (de ex. varianta v1.7 pentru Android TV).
rm -rf "$BUILD"
mkdir -p "$GEN" "$KOTLIN_OUT" "$R_OUT" "$DEX_OUT" "$DIST"
rm -f "$APK" "$APK.idsig"

SRC="$ROOT/app/src/main"
RES="$SRC/res"
MANIFEST="$SRC/AndroidManifest.xml"

echo "==> 1/7 aapt2 compile (resurse)"
"$AAPT2" compile --dir "$RES" -o "$BUILD/res.zip"

echo "==> 2/7 aapt2 link (APK de bază + R.java)"
"$AAPT2" link \
    -o "$APK_UNSIGNED" \
    -I "$ANDROID_JAR" \
    --manifest "$MANIFEST" \
    -R "$BUILD/res.zip" \
    --auto-add-overlay \
    -A "$SRC/assets" \
    --java "$GEN" \
    --min-sdk-version "$MIN_SDK" \
    --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME"

echo "==> 3/7 ecj (R.java -> .class)"
find "$GEN" -name '*.java' > "$BUILD/r-sources.txt"
"$JAVA" -jar "$ECJ_JAR" -nowarn -1.8 -d "$R_OUT" "@$BUILD/r-sources.txt"

echo "==> 4/7 kotlinc (Kotlin -> .class)"
mapfile -t KT_FILES < <(find "$SRC/java" -name '*.kt' | sort)
"$KOTLINC" \
    -jvm-target 1.8 \
    -cp "$ANDROID_JAR:$R_OUT" \
    -d "$KOTLIN_OUT" \
    "${KT_FILES[@]}"

echo "==> 5/7 d8 (.class -> classes.dex)"
"$JAVA" -cp "$D8_JAR" com.android.tools.r8.D8 \
    --min-api "$MIN_SDK" \
    --lib "$ANDROID_JAR" \
    --output "$DEX_OUT" \
    $(find "$KOTLIN_OUT" -name '*.class') \
    $(find "$R_OUT" -name '*.class') \
    "$KOTLIN_HOME/lib/kotlin-stdlib.jar"

echo "==> 6/7 ambalare + semnare"
# classes.dex trebuie adăugat la rădăcina arhivei, cu exact acest nume.
cp "$DEX_OUT/classes.dex" "$BUILD/classes.dex"
( cd "$BUILD" && zip -q -j base-unsigned.apk classes.dex && mv base-unsigned.apk "$APK" )
"$JAVA" -jar "$APKSIGNER_JAR" sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --key-pass pass:android \
    "$APK"

echo "==> 7/7 verificare"
"$JAVA" -jar "$APKSIGNER_JAR" verify --print-certs "$APK" | head -5
"$AAPT2" dump badging "$APK" > "$BUILD/badging.txt" 2>&1 || true
sed -n '1,8p' "$BUILD/badging.txt"
ls -lh "$APK"
echo
echo "Gata: $APK"
