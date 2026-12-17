#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
out="${1:-bin/SubnoteBridge}"
mkdir -p "$(dirname "$out")"
cache=$(mktemp -d)
trap 'rm -rf "$cache"' EXIT
swiftc -parse-as-library -O -module-cache-path "${SWIFT_CACHE:-$cache}" -target "$(uname -m)-apple-macosx15.0" native/Bridge.swift native/Playback.swift -o "$out"
codesign --force --sign - --identifier local.subnote.portable.bridge "$out"
