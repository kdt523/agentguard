#!/usr/bin/env bash
# Downloads Verified MCP Tools (CC-BY-4.0) into benchmarks/data/raw/verified (gitignored).
set -euo pipefail
cd "$(dirname "$0")/../.."
d=benchmarks/data/raw/verified; mkdir -p "$d"
[[ -s "$d/tools.jsonl" ]] || curl -fsSL -o "$d/tools.jsonl" \
  https://huggingface.co/datasets/AgenticResourceDiscovery/verified-mcp-tools/resolve/main/tools.jsonl
