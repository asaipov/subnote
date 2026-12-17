#!/bin/bash
set -euo pipefail
prefix="$(brew --prefix)/opt"
w="$prefix/whisper.cpp"
[[ -e "$w/include/whisper.h" && -e "$prefix/ggml/include/ggml.h" ]] || { echo "Install whisper.cpp and ggml" >&2; exit 1; }
version="$(basename "$(cd "$w" && pwd -P)")"
version="${version%%_*}"
dir="$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
clang -O2 -mmacosx-version-min=15.0 -fobjc-arc -c "$dir/metal.m" -o "$tmp/metal.o"
clang -DSUBNOTE_METAL -framework Metal -framework Foundation "$tmp/metal.o" -O3 -mmacosx-version-min=15.0 -DSUBNOTE_VERSION="\"$version\"" -I"$w/include" -I"$prefix/ggml/include" -L"$w/lib" -lwhisper -L"$prefix/ggml/lib" -lggml -lggml-base "$(dirname "$0")/stream.c" -o "$1"
codesign --force --sign - "$1"
