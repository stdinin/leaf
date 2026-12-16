#!/usr/bin/env bash
set -euo pipefail
: "${JSON_JAR:?Set JSON_JAR to an org.json JAR}"
test_dir=$(mktemp -d)
trap 'rm -rf "$test_dir"' EXIT
javac -cp "$JSON_JAR" -d "$test_dir" Archive.java ShelfMerge.java LanBlocks.java LanSync.java LanLobby.java LanIdentity.java tests/ShelfMergeTest.java tests/LanWireTest.java
java -cp "$test_dir:$JSON_JAR" studio.leaf.reader.ShelfMergeTest
keytool -genkeypair -keystore "$test_dir/test-signing.p12" -storepass android -keypass android \
    -alias qa -keyalg EC -groupname secp256r1 -dname "CN=Leaf LAN Fixture" -validity 1 > /dev/null 2>&1
java -cp "$test_dir:$JSON_JAR" studio.leaf.reader.LanWireTest "$test_dir/test-signing.p12"
