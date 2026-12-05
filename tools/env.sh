#!/usr/bin/env bash
# Mediul de compilare pentru TVRomania. Se încarcă cu: source tools/env.sh
export TOOLCHAIN="${TOOLCHAIN:-$HOME/toolchain}"
export JAVA_HOME="$TOOLCHAIN/jdk/jdk4py/java-runtime"
export KOTLIN_HOME="$TOOLCHAIN/kotlin2"
export ANDROID_TOOLS="$TOOLCHAIN/android"
export AAPT2="$ANDROID_TOOLS/aapt2"
export ANDROID_JAR="$ANDROID_TOOLS/android.jar"
export D8="$ANDROID_TOOLS/d8.jar"
export APKSIGNER="$ANDROID_TOOLS/apksigner.jar"
export ECJ="$ANDROID_TOOLS/ecj-3.45.0.jar"
export KEYSTORE="$ANDROID_TOOLS/debug.keystore"
export PATH="$JAVA_HOME/bin:$KOTLIN_HOME/bin:$PATH"
