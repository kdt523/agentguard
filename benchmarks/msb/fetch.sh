#!/usr/bin/env bash
# Clones MSB at the pinned commit into benchmarks/data/raw/msb/repo (gitignored). Nothing is executed.
set -euo pipefail
cd "$(dirname "$0")/../.."
COMMIT=c1d6a70171e4d2c44c87a2ae909d13df00c6aa8d
SRC=benchmarks/data/raw/msb/repo
[[ -d "$SRC/.git" ]] || git clone -q https://github.com/dongsenzhang/MSB.git "$SRC"
git -C "$SRC" fetch -q origin "$COMMIT" 2>/dev/null || true
git -C "$SRC" checkout -q "$COMMIT"
