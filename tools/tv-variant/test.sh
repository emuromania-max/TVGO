#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source tools/env.sh
WORK=build/tv-tests
mkdir -p "$WORK"
"$KOTLIN_HOME/bin/kotlinc" tools/selftest/org-json-stub.kt -d "$WORK"
"$JAVA_HOME/bin/java" -jar "$ECJ" -source 1.8 -target 1.8 -encoding UTF-8 \
    -classpath "$ANDROID_JAR:$WORK:$KOTLIN_HOME/lib/kotlin-stdlib.jar" -d "$WORK" \
    tools/original-player/{DirectHls,LocalHlsProxy,SiteServers}.java \
    tools/tv-variant/{TvSources,TvGuide,TvTests}.java
"$JAVA_HOME/bin/java" -cp "$WORK:$KOTLIN_HOME/lib/kotlin-stdlib.jar" com.tvrongo.app.ui.TvTests
