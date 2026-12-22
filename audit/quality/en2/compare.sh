#!/bin/bash
# Run in Portable with local snapshots and the hash-checked capture from this audit.
set -euo pipefail
q=build/quality-en2
d=audit/quality
j=dist/Subnote-Local.app/Contents/runtime/bin/java
out=$(mktemp -d "$q/check.XXXXXX")
echo "$out"
shasum -a256 -c "$q/frozen.sha" "$q/jars.sha" "$d/en2/fingerprints"
mkdir -p "$out/tests" "$out/home"
javac --release 17 -cp "$q/new/Subnote.jar" -d "$out/tests" tests/FleursReplay.java "$d"/{WordBench,ReplayScores,LatencyPaint,Soak}.java
ln -s "$PWD/$q/en.words" "$out/en.words"
for v in base new; do
    run=("$j" -Xmx512m "-Duser.home=$PWD/$out/home" -Djava.awt.headless=true -cp "$q/$v/Subnote.jar:$out/tests")
    for group in meeting read; do
        "${run[@]}" ReplayScores "$q/$group" standard EN > "$out/$v-$group.tsv"
    done
    "${run[@]}" WordBench "$out/en.words" > "$out/$v.words.tsv"
done
LANGUAGES=en SUBNOTE_LABELS="$d/en2" python3 "$d/words.py" "$out" new > "$out/word-scores.tsv"
python3 "$d/en2/summary.py" "$out"
if [ "${1:-}" = --paint ]; then
    for v in base new; do
        "$j" -Xmx384m "-Duser.home=$PWD/$out/home" -Djava.awt.headless=true -cp "$q/$v/Subnote.jar:$out/tests" LatencyPaint "$q/meeting/meeting0.raw" 80 > "$out/$v.paint"
        python3 "$d/en2/timing.py" "$q/ami0.times" "$out/$v.paint" 80
    done
fi
