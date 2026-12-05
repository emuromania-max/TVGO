#!/usr/bin/env bash
# Builds a distinct TV package from the existing, unchanged tvgov1++ APK.
set -euo pipefail
cd "$(dirname "$0")/.."
source tools/env.sh
BASE='dist/tvgov1++.apk'
OUT='dist/TVGO-TV-liquid.apk'
WORK='build/tv-variant'
for tool in "$JAVA_HOME/bin/java" "$ECJ" "$ANDROID_JAR" "$D8" "$APKSIGNER" "$KEYSTORE" "$BASE"; do
    [[ -f "$tool" ]] || { echo "Missing $tool; run tools/restore-toolchain.sh" >&2; exit 1; }
done
# Fail early if the selected stable base no longer matches this extension.
python3 tools/test-tvgov1++.py
rm -rf "$WORK"
mkdir -p "$WORK/stub/com/tvrongo/app/ui" "$WORK/classes" "$WORK/dex"
cp tools/original-player/PlayerActivity.java.stub "$WORK/stub/com/tvrongo/app/ui/PlayerActivity.java"
"$JAVA_HOME/bin/java" -jar "$ECJ" -source 1.8 -target 1.8 -encoding UTF-8 \
    -classpath "$ANDROID_JAR" -d "$WORK/classes" \
    "$WORK/stub/com/tvrongo/app/ui/PlayerActivity.java" \
    tools/original-player/{DirectHls,LocalHlsProxy,PlaybackMonitor,SiteServers}.java \
    tools/tv-variant/{TvPlayerActivity,TvHomeActivity,TvChannelList,TvCatalog,TvGuide,TvSources}.java
mapfile -t CLASSES < <(find "$WORK/classes/com/tvrongo/app/ui" -name '*.class' ! -name 'PlayerActivity.class' | sort)
"$JAVA_HOME/bin/java" -cp "$D8" com.android.tools.r8.D8 --min-api 24 --lib "$ANDROID_JAR" \
    --classpath "$WORK/classes" --output "$WORK/dex" "${CLASSES[@]}"
python3 tools/tv-variant/patch-tv.py --base "$BASE" --extension "$WORK/dex/classes.dex" --out "$WORK/unsigned.apk"
cp "$WORK/unsigned.apk" "$OUT"
"$JAVA_HOME/bin/java" -jar "$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android "$OUT"
"$JAVA_HOME/bin/java" -jar "$APKSIGNER" verify --verbose "$OUT" | head -6
"$AAPT2" dump badging "$OUT" | grep -E '^package:|^application-label:|^launchable-activity:|^leanback-launchable-activity:' | head -5
printf '\nBuilt %s\n' "$OUT"
