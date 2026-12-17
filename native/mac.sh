#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
mkdir -p bin
cache=$(mktemp -d)
trap 'rm -rf "$cache"' EXIT
swiftc -parse-as-library -O -module-cache-path "${SWIFT_CACHE:-$cache}" -target "$(uname -m)-apple-macosx15.0" native/Capture.swift -Xlinker -sectcreate -Xlinker __TEXT -Xlinker __info_plist -Xlinker "$PWD/native/Capture.plist" -o bin/SubnoteCapture
codesign --force --sign - bin/SubnoteCapture
