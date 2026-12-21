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
