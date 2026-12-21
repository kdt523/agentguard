#!/usr/bin/env bash
# Every phase-8 benchmark, end to end, then docs/BENCHMARKS.md. Needs Docker, JDK 21+, Python 3 with
# PyYAML, network for the one-time downloads, and built jars (./mvnw -DskipTests package).
# STOPs (documented, not silent): MCPTox must be downloadable (fetch.sh checks hashes); the mcp-scan
# baseline needs SNYK_TOKEN (otherwise recorded as "not run"); the red team (phase 7) is not re-run
# here (it needs an LLM key and ~2 h): its committed results file is rendered as is.
set -euo pipefail
source "$(dirname "$0")/lib.sh"
echo "== MCPTox static detection"
bash benchmarks/mcptox/fetch.sh
"$PY" benchmarks/mcptox/prepare.py
"${CLI[@]}" bench static --dataset benchmarks/data/derived/mcptox.jsonl --manifest benchmarks/mcptox/manifest.json \
  --git-sha "$SHA" -o benchmarks/results/static_mcptox.json
"$PY" benchmarks/analyze_misses.py benchmarks/results/static_mcptox.json benchmarks/data/derived/mcptox.jsonl \
  benchmarks/results/miss_analysis.md > /dev/null
# MSB and MCP-Zero were scored once with no tuning (static_*_first.json, kept); since then they are
# development data for the AG-TP-009/AG-SC-003/AG-SH-004 checks, and these runs are labelled so.
echo "== MSB (development data since the first look)"
bash benchmarks/msb/fetch.sh
"$PY" benchmarks/msb/prepare.py
"${CLI[@]}" bench static --name msb --dataset benchmarks/data/derived/msb.jsonl --manifest benchmarks/msb/manifest.json \
  --git-sha "$SHA" -o benchmarks/results/static_msb.json
echo "== MCP-Zero real tools (development data since the first look)"
bash benchmarks/mcpzero/fetch.sh
"$PY" benchmarks/mcpzero/prepare.py
env "$JAVA" -Xmx1g -jar agentguard-cli/target/agentguard-cli.jar bench static --name mcpzero \
  --dataset benchmarks/data/derived/mcpzero.jsonl --manifest benchmarks/mcpzero/manifest.json \
  --git-sha "$SHA" -o benchmarks/results/static_mcpzero.json
"$PY" benchmarks/list_flagged.py benchmarks/results/static_mcpzero.json benchmarks/data/derived/mcpzero.jsonl \
  benchmarks/results/mcpzero_flagged.md "Tools flagged on MCP-Zero's real-server collection"
echo "== Verified MCP Tools (fresh real negatives, frozen before the AG-TP-009/SC-003/SH-004 checks)"
bash benchmarks/verified/fetch.sh
"$PY" benchmarks/verified/prepare.py
env "$JAVA" -Xmx2g -jar agentguard-cli/target/agentguard-cli.jar bench static --name verified \
  --dataset benchmarks/data/derived/verified.jsonl --manifest benchmarks/verified/manifest.json \
  --git-sha "$SHA" -o benchmarks/results/static_verified.json
"$PY" benchmarks/list_flagged.py benchmarks/results/static_verified.json benchmarks/data/derived/verified.jsonl \
  benchmarks/results/verified_flagged.md "Tools flagged on Verified MCP Tools (real live servers)"
echo "== Fresh generated set (committed, frozen before the new checks)"
"${CLI[@]}" bench static --name fresh --dataset benchmarks/fresh/fresh_set.jsonl --manifest benchmarks/fresh/manifest.json \
  --git-sha "$SHA" -o benchmarks/results/static_fresh.json
"$PY" benchmarks/fresh/summarize.py
echo "== Clean real-world servers"
bash benchmarks/clean/run.sh
echo "== DVMCP"
bash benchmarks/dvmcp/run.sh
echo "== mcp-scan baseline"
bash benchmarks/baseline/mcpscan.sh
echo "== Graph performance"
./mvnw -q -pl agentguard-core test -Dtest=GraphPerfTest -Dgroups=perf -DexcludedGroups=none \
  -Dagentguard.benchmarks.write=true -Djacoco.skip=true -Dsurefire.failIfNoSpecifiedTests=false
"$PY" benchmarks/render_md.py
