#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
out="${1:-bin/libSubnoteGlass.dylib}"
mkdir -p "$(dirname "$out")"
jdk="${JAVA_HOME:-$(/usr/libexec/java_home)}"
clang -dynamiclib -fobjc-arc -O2 -mmacosx-version-min=15.0 -I"$jdk/include" -I"$jdk/include/darwin" -framework AppKit -framework QuartzCore native/Glass.m -o "$out"
codesign --force --sign - "$out"
