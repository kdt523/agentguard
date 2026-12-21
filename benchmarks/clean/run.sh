#!/usr/bin/env bash
# False-positive measurement on real, clean, official MCP servers (phase 8.1/8.2).
# Every server in benchmarks/clean_servers.yaml (pinned versions, owner-confirmed) runs ONLY in the
# network-less sandbox (one networked install of its package, no secrets). Writes
# benchmarks/results/static_clean.json and benchmarks/results/false_positives.md.
set -euo pipefail
source "$(dirname "$0")/../lib.sh"
bash deploy/sandbox/build.sh
start_app
SCAN="$(mktemp)"
set +e
"${CLI[@]}" scan --server "http://localhost:$PORT" --config benchmarks/clean/mcp.json --format json -o "$SCAN"
code=$?
set -e
[[ $code == 0 || $code == 1 ]] || { echo "scan failed (exit $code)"; exit $code; }
"$PY" benchmarks/clean/summarize.py "$SCAN" benchmarks/clean_servers.yaml "$SHA" \
  benchmarks/results/static_clean.json benchmarks/results/false_positives.md
