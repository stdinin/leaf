#!/bin/bash
set -eu
t=$(mktemp -d)
trap 'rm -rf "$t"' EXIT
cp ArchiveCheck.test "$t/ArchiveCheck.java"
javac -encoding UTF-8 -d "$t" Archive.java "$t/ArchiveCheck.java"
java -Djava.io.tmpdir="$t" -cp "$t" studio.leaf.reader.ArchiveCheck
javac -encoding UTF-8 -cp "$t" -d "$t" ArticleSwap.java tests/ArticleSwapTest.java
java -Djava.io.tmpdir="$t" -cp "$t" studio.leaf.reader.ArticleSwapTest
