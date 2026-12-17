#!/bin/bash
# Optional Core ML process. Use a matching whisper.cpp release and Homebrew ggml.
set -euo pipefail
src="$1/src"
target="$2"
root="$(cd "$(dirname "$0")" && pwd)"
ggml="$(brew --prefix)/opt/ggml"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
flags=(-I"$ggml/include" -I"$1/include" -I"$src" '-DWHISPER_VERSION="1.9.6"' -DWHISPER_USE_COREML -O3 -mmacosx-version-min=15.0)
clang++ -std=c++17 "${flags[@]}" -c "$src/whisper.cpp" -o "$work/whisper.o"
clang++ -std=c++17 "${flags[@]}" -c "$src/aneforge/whisper-aneforge.cpp" -o "$work/ane.o"
for file in "$src"/coreml/whisper-*.m "$src"/coreml/whisper-*.mm; do
  clang "${flags[@]}" -fobjc-arc -c "$file" -o "$work/$(basename "$file").o"
done
clang "${flags[@]}" '-DSUBNOTE_VERSION="1.9.6"' -DSUBNOTE_COREML -c "$root/stream.c" -o "$work/stream.o"
clang++ -o "$target" "$work"/*.o -L"$ggml/lib" -lggml -lggml-base -framework CoreML -framework Foundation
codesign --force --sign - "$target"
