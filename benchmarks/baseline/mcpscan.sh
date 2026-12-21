#!/usr/bin/env bash
# Baseline: Snyk Agent Scan (formerly Invariant Labs' mcp-scan) on the same inputs (phase 8.2).
# It cannot run offline: tool names and descriptions are sent to Snyk's analysis API and a Snyk
# account token (SNYK_TOKEN, free tier with a daily limit) is required. Sending third-party data to
# an outside service is the owner's decision, so without SNYK_TOKEN this records "not run" and why.
set -euo pipefail
source "$(dirname "$0")/../lib.sh"
OUT=benchmarks/results/baseline_mcpscan.json
if [[ -z "${SNYK_TOKEN:-}" ]]; then
  "$PY" - "$OUT" "$SHA" <<'PY'
import json, sys
json.dump({
    "benchmark": "baseline_mcpscan",
    "gitSha": sys.argv[2],
    "tool": "snyk/agent-scan (formerly invariantlabs-ai/mcp-scan)",
    "status": "not run",
    "reason": "requires a Snyk account token (SNYK_TOKEN) and sends tool names and descriptions to "
              "Snyk's remote analysis API; it has no offline mode. The free tier is limited per day.",
}, open(sys.argv[1], "w", encoding="utf-8", newline="\n"), indent=2)
PY
  echo "mcp-scan baseline: not run (no SNYK_TOKEN)"
  exit 0
fi
echo "SNYK_TOKEN is set, but running agent-scan on the MCPTox tools is not implemented yet" >&2
exit 2
