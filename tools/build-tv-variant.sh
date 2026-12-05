#!/usr/bin/env bash
# Rebuild TVRomania from its inherited binary base, source and branding.
set -euo pipefail
cd "$(dirname "$0")/.."
source tools/env.sh
BASE='vendor/tvron-original.zip'
OUT='dist/TVRomania.apk'
WORK='build/tvromania'
for tool in "$JAVA_HOME/bin/java" "$ECJ" "$ANDROID_JAR" "$D8" "$APKSIGNER" "$KEYSTORE" "$AAPT2" "$BASE"; do
    [[ -f "$tool" ]] || { echo "Missing $tool; run bash tools/restore-toolchain.sh" >&2; exit 1; }
done
echo 'da2c84ecff7543300b51b1363c0b5476854b744179fba0676e871be45837244c  vendor/tvron-original.zip' | sha256sum -c -
rm -rf "$WORK"
mkdir -p "$WORK/stub/com/tvrongo/app/ui" "$WORK/classes" "$WORK/dex" "$WORK/branding"
cp tools/original-player/PlayerActivity.java.stub "$WORK/stub/com/tvrongo/app/ui/PlayerActivity.java"
"$JAVA_HOME/bin/java" -jar "$ECJ" -source 1.8 -target 1.8 -encoding UTF-8 \
    -classpath "$ANDROID_JAR" -d "$WORK/classes" \
    "$WORK/stub/com/tvrongo/app/ui/PlayerActivity.java" \
    tools/original-player/{DirectHls,LocalHlsProxy,PlaybackMonitor,SiteServers}.java \
    tools/tv-variant/{TvPlayerActivity,TvHomeActivity,TvChannelList,TvCatalog,TvGuide,TvSources}.java
mapfile -t CLASSES < <(find "$WORK/classes/com/tvrongo/app/ui" -name '*.class' ! -name 'PlayerActivity.class' | sort)
"$JAVA_HOME/bin/java" -cp "$D8" com.android.tools.r8.D8 --min-api 24 --lib "$ANDROID_JAR" \
    --classpath "$WORK/classes" --output "$WORK/dex" "${CLASSES[@]}"
python3 tools/tv-variant/branding.py "$WORK/branding"
"$AAPT2" compile --dir "$WORK/branding/res" -o "$WORK/branding/compiled.zip"
cat > "$WORK/branding/AndroidManifest.xml" <<'MANIFEST'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.tvrongo.branding"><application /></manifest>
MANIFEST
"$AAPT2" link -I "$ANDROID_JAR" --min-sdk-version 24 --target-sdk-version 34 --manifest "$WORK/branding/AndroidManifest.xml" \
    -o "$WORK/branding/resources.apk" "$WORK/branding/compiled.zip"
python3 tools/tv-variant/patch-tv.py --base "$BASE" --extension "$WORK/dex/classes.dex" \
    --branding-apk "$WORK/branding/resources.apk" --branding-dir "$WORK/branding" --out "$WORK/unsigned.apk"
mkdir -p dist
cp "$WORK/unsigned.apk" "$WORK/signed.apk"
"$JAVA_HOME/bin/java" -jar "$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android "$WORK/signed.apk"
SIGNER=$("$JAVA_HOME/bin/java" -jar "$APKSIGNER" verify --print-certs "$WORK/signed.apk" | grep 'Signer #1 certificate SHA-256 digest:' | awk '{print $NF}')
[[ "$SIGNER" == '483f475dbcbac2caf73cfe0bf639a73cbceb16c4f39245babc048daec3c0fbf1' ]] || { echo 'Signing key differs from the published TV app; refusing incompatible update' >&2; exit 1; }
cp "$WORK/signed.apk" "$OUT"
"$JAVA_HOME/bin/java" -jar "$APKSIGNER" verify --verbose "$OUT" | head -6
"$AAPT2" dump badging "$OUT" | grep -E '^package:|^application-label:|^launchable-activity:|^leanback-launchable-activity:|^application-banner:' | head -6
printf '\nBuilt %s\n' "$OUT"
