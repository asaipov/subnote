#!/bin/bash
# From the Portable directory. First create the variants and the compressed
# decoder responses. Replays never open a model or read the audio again.
set -eu
w=$1; data=$2; shift 2
out="$w/$data/scorer"
mkdir -p "$out"
javac --release 17 -cp "$w/base/Subnote.jar" -d "$out" tests/FleursReplay.java audit/quality/{ReplayScores,BeamAudit}.java
score(){
  java -Xmx384m -Duser.home="$PWD/$w/empty" -Djava.awt.headless=true -Drank="$rank" -cp "$jar:$out" "$@"
}
for variant in base rank boundary dispute combined; do
  rank=false
  jar="$w/$variant/Subnote.jar"
  if [ "$variant" = rank ]; then jar="$w/base/Subnote.jar"; rank=true; fi
  score ReplayScores "$w/$data" beam "$@" >"$w/$data/$variant.tsv.tmp"
  mv "$w/$data/$variant.tsv.tmp" "$w/$data/$variant.tsv"
done
jar="$w/base/Subnote.jar"
score BeamAudit "$w/$data" "$@" > "$w/$data/paths.tsv"
