#!/usr/bin/env bash
set -euo pipefail
: "${JSON_JAR:?Set JSON_JAR to the org.json JAR}"
test_dir=$(mktemp -d)
trap 'rm -rf "$test_dir"' EXIT
javac -encoding UTF-8 -cp "$JSON_JAR" -d "$test_dir" Archive.java ManduMarks.java tests/ManduMarksTest.java
java -cp "$test_dir:$JSON_JAR" studio.leaf.reader.ManduMarksTest "$@"
