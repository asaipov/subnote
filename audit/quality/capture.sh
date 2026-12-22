#!/bin/bash
set -eu
w=$(cd "$(dirname "$0")" && pwd)
exec java -Xmx512m -Duser.home="$w/empty" -Djava.awt.headless=true -cp "$w/capture:$w/base/Subnote.jar" Capture "$@"
