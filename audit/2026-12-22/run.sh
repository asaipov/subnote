#!/bin/bash
# Run from Portable. No network, no changes to the installed app or test suite.
set -euo pipefail
d="$PWD/audit/2026-12-22"
app="$PWD/dist/Subnote-Local.app/Contents"
res="$app/Resources"
jar="$res/Subnote.jar"
java_app="$app/runtime/bin/java"
mkdir -p build
work=$(mktemp -d "$PWD/build/generalization.XXXXXX")
echo "Work directory $work"
mkdir -p "$work/home" "$work/stats" "$work/classes"
run_java() {
    "$java_app" -Xmx512m -Duser.home="$work/home" -Djava.awt.headless=true -cp "$jar:$work/classes" "$@"
}
javac --release 17 -encoding UTF-8 -cp "$jar" -d "$work/classes" "$d/"*Audit.java
run_java PropertiesAudit | tee "$work/stats/properties.tsv"
if [ "$#" -eq 0 ]; then exit 0; fi
if [ "$#" -lt 4 ]; then
    echo "Expected absolute paths to data, language directory, CT2 & SentencePiece build directory, sherpa source" >&2
    exit 2
fi
data=$1
packs=$2
deps=$3
sherpa=$4
for dir in "$data" "$packs" "$deps" "$sherpa"; do
    case "$dir" in /*) test -d "$dir";; *) echo "Use absolute paths" >&2; exit 2;; esac
done
mkdir -p "$work/home/Library/Application Support/Subnote"
ln -s "$packs" "$work/home/Library/Application Support/Subnote/languages"
cp "$d/replay/"*.py "$work/"
for lang in en_us de_de ko_kr ru; do
    ln -s "$data/$lang.tsv" "$work/$lang.tsv"
done
(cd "$work" && shasum -a 256 -c "$d/references.sha256")
for lang in en_us de_de ko_kr; do
    ln -s "$data/$lang.tar.gz" "$work/$lang.tar.gz"
    python3 "$work/extract.py" "$lang"
done
python3 "$work/join.py"
run_java CoverageAudit "$work" | tee "$work/stats/coverage.tsv"
python3 "$work/instrument.py"
javac --release 17 -encoding UTF-8 -cp "$jar" -d "$work/classes" \
    "$d/replay/"*.java "$work/Nemotron.java" tests/FleursReplay.java
# Independent check against packaged classes, changing only the test loop to include EN.
mkdir -p "$work/check-jar"
sed 's/List.of(VideoLanguage.DE,VideoLanguage.KO)/List.of(VideoLanguage.EN, VideoLanguage.DE,VideoLanguage.KO)/' \
    tests/FleursReplay.java > "$work/FleursReplay.java"
javac --release 17 -encoding UTF-8 -cp "$jar" -d "$work/check-jar" "$work/FleursReplay.java"
patch -s -o "$work/switch.c" native/nemotron.c < "$d/replay/switch.patch"
patch -s -o "$work/mtbeam.cpp" native/opus.cpp < "$d/replay/beam.patch"
python3 "$work/attention_src.py"
for program in mtbeam attention; do
    clang++ -O3 -std=c++17 -mmacosx-version-min=15.0 -I"$deps/CTranslate2-4.9.3/include" \
        -I"$deps/sentencepiece-0.2.1/src" -I"$deps/spbuild" "$work/$program.cpp" \
        "$deps/spbuild/src/libsentencepiece.a" "$res/bin/libctranslate2.4.dylib" \
        -Wl,-rpath,"$res/bin" -o "$work/$program"
done
clang -O3 -mmacosx-version-min=15.0 -I"$sherpa" "$work/switch.c" \
    -L"$res/bin" -lsherpa-onnx-c-api -Wl,-rpath,"$res/bin" -o "$work/switch"
if [ "$#" -eq 5 ] && [ "$5" = "--prepare-only" ]; then exit 0; fi
for lang in EN DE KO; do
    for dataset in "$work" "$work/continuous"; do
        "$java_app" -Xmx512m -Duser.home="$work/home" -Djava.awt.headless=true \
            -cp "$work/classes:$jar" Dual "$dataset" "$lang" > "$dataset/$lang.tsv"
    done
done
"$java_app" -Xmx512m -Duser.home="$work/home" -Djava.awt.headless=true \
    -cp "$jar:$work/check-jar" FleursReplay "$work" > "$work/jar.tsv"
run_java WordAudit "$work" "$d/diagnostic.tsv" > "$work/words.tsv"
python3 "$work/mt.py" "$res" "$work/home"
python3 "$work/mt.py" "$res" "$work/home" --single
python3 "$work/attention.py" "$res" "$work/home" > "$work/stats/attention.tsv"
for run in switch isolated; do
    python3 "$work/switch.py" "$res" "$work/home" > "$work/$run.tsv"
done
python3 "$d/summarize.py" "$work" "$work/stats"
