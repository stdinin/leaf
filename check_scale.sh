#!/usr/bin/env bash
# Run from the repository root with a JDK and JSON_JAR=/path/to/org.json.jar.
# Example: JSON_JAR=/path/to/json.jar bash check_scale.sh
set -euo pipefail
: "${JSON_JAR:?Set JSON_JAR to an org.json JAR}"
test_dir=$(mktemp -d)
trap 'rm -rf "$test_dir"' EXIT
javac -encoding UTF-8 -cp "$JSON_JAR" -d "$test_dir" \
    Archive.java ShelfIndex.java ZhLinks.java tests/ZhLinksTest.java tests/ShelfScaleTest.java
java -cp "$test_dir:$JSON_JAR" studio.leaf.reader.ZhLinksTest
java -Xmx256m -Djava.io.tmpdir="$test_dir" -cp "$test_dir:$JSON_JAR" studio.leaf.reader.ShelfScaleTest
