#!/bin/bash
set -eu
w=$1
mkdir -p "$w/cost"
python3 - "$w" <<'PY'
from pathlib import Path
import sys
w=Path(sys.argv[1])
for resource in ['bin','nemotron']:
    link=w/'combined'/resource
    if not link.exists():link.symlink_to((w/'next'/resource).resolve(),target_is_directory=True)
s=(w/'combined/Nemotron.java').read_text()
i=s.index('if(verify||config.search()')
end=s.index('env.put("SUBNOTE_NBEST"',i)
s=s[:i]+'if(Boolean.getBoolean("audit.paths"))'+s[end:]
(w/'cost/Nemotron.java').write_text(s)
PY
jar="$w/combined/Subnote.jar"
javac --release 17 -cp "$jar" -d "$w/cost" "$w/cost/Nemotron.java" audit/quality/PathCost.java
java -Djava.awt.headless=true -Duser.home="$PWD/$w/empty" -Xmx384m -cp "$w/cost:$jar" PathCost "$w/pilot"
