#!/bin/bash
set -eu
cd "$(dirname "$0")"
jvm=java
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
    jvm="$JAVA_HOME/bin/java"
elif [[ "$(uname -s)" == Darwin ]]; then
    for home in "$(/usr/libexec/java_home -v '17+' -F 2>/dev/null || true)" /Applications/{GoLand,IntelliJ\ IDEA,DataGrip}.app/Contents/jbr/Contents/Home; do
        if [[ -n "$home" && -x "$home/bin/java" ]]; then
            jvm="$home/bin/java"
            break
        fi
    done
fi
exec "$jvm" -jar Subnote.jar "$@"
