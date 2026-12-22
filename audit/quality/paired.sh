#!/bin/bash
# Keep the original holdout order. Links only, no changes to input audio.
set -eu
w=$1
p="$w/paired"
mkdir -p "$p/pilot"
python3 - "$w" <<'PY'
from pathlib import Path
import sys
w=Path(sys.argv[1])
p=w/'paired'
for track in w.glob('*.ogg'):
    dst=p/track.name
    if not dst.exists():dst.symlink_to(track.resolve())
total=0
with (p/'pilot/en.ref').open('w') as f:
    for row in (w/'held/en.ref').read_text().splitlines():
        cols=row.split('\t')
        dst=p/'pilot'/cols[0]
        if not dst.exists():dst.symlink_to((w/'held'/cols[0]).resolve())
        print(row,file=f)
        total+=int(cols[4])
        if total>=300*16000:break
PY
python3 audit/quality/noise.py "$p" "$w/librnnoise.dylib" en
for spec in mix:beam mix:level mix:vad filtered:beam pilot:level; do
  dataset="$p/$(echo "$spec"|cut -d: -f1)"
  mode=$(echo "$spec"|cut -d: -f2)
  date; echo "$spec"
  bash "$w/capture.sh" "$dataset" EN "$mode" > "$dataset/$mode-en.log"
  JAVA_ARGS=-Drank=false bash "$w/replay.sh" base "$dataset" "$mode" EN > "$dataset/$mode.tsv"
done
