#!/usr/bin/env bash
# Update in-place al aplicatiei mama com.tvrongo.app (TVRON GO v1.7 Leanback).
# Fara Gradle: extensie Java -> dex, patch minim original, semnare debug.
set -euo pipefail
cd "$(dirname "$0")/.."
source tools/env.sh
JAVA="$JAVA_HOME/bin/java"
BASE=dist/TVRON-GO-TV-v1.7-leanback.apk
OUT='dist/tvgov1++.apk'
WORK=build/tvgov1pp
for tool in "$JAVA" "$ECJ" "$ANDROID_JAR" "$D8" "$APKSIGNER" "$KEYSTORE"; do
    if [[ ! -f "$tool" ]]; then
        echo "Unealta lipseste: $tool (ruleaza tools/restore-toolchain.sh)" >&2
        exit 1
    fi
done
rm -rf "$WORK/classes" "$WORK/dex"
mkdir -p "$WORK/stub-src/com/tvrongo/app/ui" "$WORK/classes" "$WORK/dex"
cp tools/original-player/PlayerActivity.java.stub "$WORK/stub-src/com/tvrongo/app/ui/PlayerActivity.java"
echo '==> Compilez selectorul (stub-ul clasei mama nu intra in APK)'
"$JAVA" -jar "$ECJ" -source 1.8 -target 1.8 -encoding UTF-8 \
    -classpath "$ANDROID_JAR" -d "$WORK/classes" \
    "$WORK/stub-src/com/tvrongo/app/ui/PlayerActivity.java" \
    tools/original-player/ServerPlayerActivity.java \
    tools/original-player/SiteServers.java \
    tools/original-player/DirectHls.java \
    tools/original-player/ExtraSources.java
mapfile -t EXTENSION_CLASSES < <(find "$WORK/classes/com/tvrongo/app/ui" \
    \( -name 'ServerPlayerActivity*.class' -o -name 'SiteServers.class' -o -name 'SiteServers$*.class' -o -name 'DirectHls*.class' -o -name 'ExtraSources.class' -o -name 'ExtraSources$*.class' \) | sort)
"$JAVA" -cp "$D8" com.android.tools.r8.D8 --min-api 24 \
    --lib "$ANDROID_JAR" --classpath "$WORK/classes" --output "$WORK/dex" \
    "${EXTENSION_CLASSES[@]}"
echo '==> Clonare original + redirect player'
python3 tools/patch-original-player.py --original "$BASE" \
    --extension-dex "$WORK/dex/classes.dex" \
    --extra-asset app/src/main/assets/streams_extra.json \
    --out "$WORK/unsigned.apk"
cp "$WORK/unsigned.apk" "$OUT"
echo '==> Semnare si verificare'
"$JAVA" -jar "$APKSIGNER" sign --ks "$KEYSTORE" \
    --ks-pass pass:android --key-pass pass:android "$OUT"
"$JAVA" -jar "$APKSIGNER" verify --verbose --print-certs "$OUT" | head -9
"$AAPT2" dump badging "$OUT" | grep -E '^package:|^application-label:|^launchable-activity:|^leanback-launchable-activity:' | head -5
printf '\nGata: %s\n' "$OUT"
