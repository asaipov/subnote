#!/bin/bash
set -eu
w=$(cd "$(dirname "$0")" && pwd)
jar="$w/$1/Subnote.jar"
out="$w/$1/score"
mkdir -p "$out"
javac --release 17 -cp "$jar" -d "$out" tests/FleursReplay.java audit/quality/ReplayScores.java
shift
exec java -Xmx384m -Duser.home="$w/empty" -Djava.awt.headless=true -cp "$jar:$out" ReplayScores "$@"
