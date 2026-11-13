#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source tools/env.sh
WORK=build/site-servers-test
mkdir -p "$WORK"
"$KOTLIN_HOME/bin/kotlinc" tools/selftest/org-json-stub.kt -d "$WORK"
"$JAVA_HOME/bin/java" -jar "$ECJ" -source 1.8 -target 1.8 -encoding UTF-8 \
    -classpath "$ANDROID_JAR:$WORK:$KOTLIN_HOME/lib/kotlin-stdlib.jar" -d "$WORK" \
    tools/original-player/SiteServers.java tools/original-player/SiteServersTest.java \
    tools/original-player/ExtraSources.java tools/original-player/ExtraSourcesTest.java
"$JAVA_HOME/bin/java" -cp "$WORK:$KOTLIN_HOME/lib/kotlin-stdlib.jar" \
    com.tvrongo.app.ui.SiteServersTest
"$JAVA_HOME/bin/java" -cp "$WORK:$ANDROID_JAR:$KOTLIN_HOME/lib/kotlin-stdlib.jar" \
    com.tvrongo.app.ui.ExtraSourcesTest
