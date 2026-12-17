#!/bin/bash
set -euo pipefail
kit="$1"
dest="$2"
mkdir -p "$dest"
cp "$kit/lib/"{libonnxruntime,libsherpa-onnx-c-api}.dylib "$dest/"
clang -Wall -O3 -mmacosx-version-min=15.0 -I"$kit/include" "$(dirname "$0")/nemotron.c" -L"$dest" -lsherpa-onnx-c-api -Wl,-rpath,@loader_path -o "$dest/SubnoteNemotron"
for exe in "$dest/"{libonnxruntime.dylib,libsherpa-onnx-c-api.dylib,SubnoteNemotron}; do
    codesign --force --sign - "$exe"
done
