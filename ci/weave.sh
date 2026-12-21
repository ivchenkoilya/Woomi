#!/bin/bash
set -euo pipefail
out=app/src/main/assets
mkdir -p "$out"
maker=$(mktemp)
trap 'rm -f "$maker"' EXIT
g++ -std=c++17 -O3 studio/weave.cpp -o "$maker"
"$maker" > "$out/fleece.r8"
test "$(wc -c < "$out/fleece.r8")" = 16777216
