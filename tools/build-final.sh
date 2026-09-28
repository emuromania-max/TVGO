#!/usr/bin/env bash
#
# Construiește aplicația finală pornind de la APK-ul original TVRON GO v1.7.
#
# De ce așa: originalul este aceeași aplicație, dar compilată cu Gradle și cu
# biblioteci reale (ExoPlayer/Media3, Room, WorkManager, Coil, OkHttp,
# corutine, AndroidX). RoTvEm reimplementează interfața și redarea doar cu
# componentele din framework, deci avea nevoie de zero biblioteci externe și
# ajungea la 823 KB. Utilizatorul a cerut explicit ca aplicația să fie
# construită din original, nu rescrisă de la zero — deci păstrăm codul,
# resursele și bibliotecile originalului și adăugăm codul RoTvEm ca dex
# suplimentar, cu manifest adaptat.
#
# Lanțul: kotlinc -> d8 -> patch manifest (AXML) -> asamblare -> semnare.
#
#   tools/build-final.sh
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

TOOLCHAIN="${TOOLCHAIN:-$HOME/toolchain}"
JAVA_HOME="${JAVA_HOME:-$TOOLCHAIN/jdk/jdk4py/java-runtime}"
KOTLIN_HOME="${KOTLIN_HOME:-$TOOLCHAIN/kotlin2}"
ANDROID_TOOLS="${ANDROID_TOOLS:-$TOOLCHAIN/android}"

ANDROID_JAR="$ANDROID_TOOLS/android.jar"
D8_JAR="$ANDROID_TOOLS/d8.jar"
APKSIGNER_JAR="$ANDROID_TOOLS/apksigner.jar"
AAPT2="${AAPT2:-$ANDROID_TOOLS/aapt2}"

JAVA="$JAVA_HOME/bin/java"
KOTLINC="$KOTLIN_HOME/bin/kotlinc"

for tool in "$ANDROID_JAR" "$D8_JAR" "$APKSIGNER_JAR" "$JAVA" "$KOTLINC" "$AAPT2"; do
    if [[ ! -e "$tool" ]]; then
        echo "Lipsește unealta: $tool" >&2
        echo "Rulează întâi: tools/restore-toolchain.sh" >&2
        exit 1
    fi
done
chmod +x "$JAVA_HOME"/bin/* "$KOTLIN_HOME"/bin/* 2>/dev/null || true
export PATH="$JAVA_HOME/bin:$KOTLIN_HOME/bin:$PATH"

MIN_SDK=21
PACKAGE="com.tvrongo.tv"
VERSION_NAME="1.8"

SRC="$ROOT/app/src/main/java"
BUILD="$ROOT/build/final"
DIST="$ROOT/dist"
ORIGINAL="$DIST/TVRON-GO-TV-v1.7-leanback.apk"
APK="$DIST/RoTvEm-debug.apk"

if [[ ! -e "$ORIGINAL" ]]; then
    echo "Lipsește APK-ul original: $ORIGINAL" >&2
    exit 1
fi

rm -rf "$BUILD"
mkdir -p "$BUILD/dex" "$BUILD/classes" "$DIST"
rm -f "$APK" "$APK.idsig"

# ------------------------------------------------------------------ codul
echo "==> 1/5 kotlinc (Kotlin -> .class)"
# Codul RoTvEm nu folosește resurse proprii: textele sunt în util/Strings.kt,
# iconițele în util/Icons.kt. Deci compilăm doar cu android.jar, fără R.java.
mapfile -t KT_FILES < <(find "$SRC" -name '*.kt' | sort)
"$KOTLINC" -jvm-target 1.8 -cp "$ANDROID_JAR" -d "$BUILD/classes" "${KT_FILES[@]}"

echo "==> 2/5 d8 (.class -> classes.dex)"
"$JAVA" -cp "$D8_JAR" com.android.tools.r8.D8 \
    --min-api "$MIN_SDK" \
    --lib "$ANDROID_JAR" \
    --output "$BUILD/dex" \
    $(find "$BUILD/classes" -name '*.class') \
    "$KOTLIN_HOME/lib/kotlin-stdlib.jar"

# --------------------------------------------------------------- manifestul
echo "==> 3/5 patch manifest (AXML, pe baza celui original)"
python3 "$ROOT/tools/patch-manifest-roTvEm.py" "$ORIGINAL" "$BUILD/AndroidManifest.xml"

# ---------------------------------------------------------------- asamblare
echo "==> 4/5 asamblare (dex-ul RoTvEm + resursele și dex-urile originale)"
python3 "$ROOT/tools/assemble-from-original.py" \
    --mine-dex "$BUILD/dex/classes.dex" \
    --manifest "$BUILD/AndroidManifest.xml" \
    --original "$ORIGINAL" \
    --banner "$ROOT/app/src/main/res/drawable-xhdpi/banner.png" \
    --assets "$ROOT/app/src/main/assets" \
    --out "$BUILD/base-unsigned.apk"

# ------------------------------------------------------------------ semnare
echo "==> 5/5 semnare + verificare"
cp "$BUILD/base-unsigned.apk" "$APK"
"$JAVA" -jar "$APKSIGNER_JAR" sign \
    --ks "$ANDROID_TOOLS/debug.keystore" \
    --ks-pass pass:android \
    --key-pass pass:android \
    "$APK"

"$JAVA" -jar "$APKSIGNER_JAR" verify --print-certs "$APK" | head -2
"$AAPT2" dump badging "$APK" > "$BUILD/badging.txt" 2>&1 || true
grep -E "^package|^application-label|launchable-activity|leanback|sdkVersion|banner" \
    "$BUILD/badging.txt" | head -8
ls -lh "$APK"
echo
echo "Gata: $APK"
