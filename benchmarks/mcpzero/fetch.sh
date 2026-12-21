#!/usr/bin/env bash
# Downloads MCP-Zero's tool collection (333 MB, Google Drive) into benchmarks/data/raw/mcpzero
# (gitignored); prepare.py checks its sha256. STOP if Google Drive refuses the automated download:
# fetch the file by hand from the link in MCP-Zero's MCP-tools/download_data.md.
set -euo pipefail
cd "$(dirname "$0")/../.."
dir=benchmarks/data/raw/mcpzero; out="$dir/mcp_tools_with_embedding.json"; mkdir -p "$dir"
[[ -s "$out" ]] && exit 0
ID=1RjBGU-AGdHdhUABoeYSztbfQlD0hjUBn
jar="$(mktemp)"; page="$(mktemp)"
curl -fsSL -c "$jar" -o "$page" "https://drive.google.com/uc?export=download&id=$ID"
uuid="$(grep -o 'name="uuid" value="[^"]*"' "$page" | sed 's/.*value="//;s/"//' || true)"
curl -fsSL -b "$jar" -o "$out" "https://drive.usercontent.google.com/download?id=$ID&export=download&confirm=t&uuid=$uuid"
