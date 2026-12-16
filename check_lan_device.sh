#!/usr/bin/env bash
set -euo pipefail
SDK=${ANDROID_HOME:-${SDK:?Set SDK or ANDROID_HOME}}
export PATH="$SDK/build-tools/35.0.0:$SDK/platform-tools:$PATH"
jar="$SDK/platforms/android-35/android.jar"
dest=$(mktemp -d)
trap 'rm -rf "$dest"' EXIT
javac -source 8 -target 8 -bootclasspath "$jar:$SDK/build-tools/35.0.0/core-lambda-stubs.jar" -d "$dest" LanBlocks.java LanSync.java LanIdentity.java LanLobby.java Archive.java ShelfMerge.java tests/{LanProbe,LanWireTest,ShelfMergeTest}.java
d8 --lib "$jar" --classpath "$dest" --min-api 26 --output "$dest/probe.jar" "$dest"/studio/leaf/reader/{LanProbe,LanWireTest*,ShelfMergeTest*}.class
if [[ -n "${TEST_DEX_ONLY:-}" ]]; then cp "$dest/probe.jar" "$TEST_DEX_ONLY";exit 0;fi
adb push "${1:-Leaf-preview.apk}" /data/local/tmp/leaf-sync.apk
adb push "$dest/probe.jar" /data/local/tmp/leaf-probe.jar
adb shell 'CLASSPATH=/data/local/tmp/leaf-sync.apk:/data/local/tmp/leaf-probe.jar app_process /system/bin studio.leaf.reader.LanProbe'
