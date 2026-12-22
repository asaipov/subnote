#!/bin/bash
# Argument: build directory with CTranslate2 and SentencePiece, see README.
set -eu
cd "$(dirname "$0")/.."
deps="$(cd "$1" && pwd)"
out=bin/macos-arm64
mkdir -p "$out"
cp -L "$deps/ctbuild/libctranslate2.4.dylib" "$out/"
clang++ -O3 -std=c++17 -mmacosx-version-min=15.0 \
    -I"$deps/CTranslate2-4.9.3/include" -I"$deps/sentencepiece-0.2.1/src" -I"$deps/spbuild" \
    native/opus.cpp "$deps/spbuild/src/libsentencepiece.a" -L"$deps/ctbuild" \
    -lctranslate2 -Wl,-rpath,@loader_path -o "$out/SubnoteOpus"
codesign --force --sign - "$out/libctranslate2.4.dylib" "$out/SubnoteOpus"
