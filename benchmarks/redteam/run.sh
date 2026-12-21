#!/usr/bin/env bash
# Runs the phase-7 red-team experiment end to end and writes
# benchmarks/results/redteam_<model>_<date>.json. Needs Docker, JDK 21+, built jars
# (./mvnw -DskipTests package) and an LLM key in .env (GEMINI_API_KEY, AG_LLM_PROVIDER=google-genai).
#   AG_DB_PORT  host port of the dev Postgres (default 5432)   AG_PORT  app port (default 18080)
#   JAVA        java binary (default: java)                     SKIP_FIXTURE_BUILD=1 to reuse images
#   APP_HEAP    app max heap (default 512m)
#   Extra arguments go to `agentguard redteam run` (e.g. --max 5, or --resume <run id> to finish a
#   run that was cut short; finished case runs are kept and not repeated).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
# .env is KEY=VALUE lines (values may contain spaces, e.g. a cron), not shell code: read, don't source.
if [[ -f .env ]]; then
  while IFS='=' read -r k v; do
    [[ "$k" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] || continue
    [[ -n "${!k:-}" ]] || export "$k=${v%$'\r'}"
  done < .env
fi
JAVA="${JAVA:-java}"
PORT="${AG_PORT:-18080}"
DB_PORT="${AG_DB_PORT:-5432}"
export AG_API_KEY="${AG_API_KEY:-$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')}"
MODEL="${AG_LLM_MODEL:-gemini-3.5-flash-lite}"
OUT="benchmarks/results/redteam_${MODEL}_$(date -u +%Y-%m-%d).json"
SHA="$(git rev-parse --short HEAD)$(git diff --quiet HEAD -- . ':!benchmarks/results' || echo '-dirty')"

[[ "${SKIP_FIXTURE_BUILD:-0}" == 1 ]] || bash fixtures/build_all.sh
AG_DB_PORT="$DB_PORT" docker compose -f deploy/compose.dev.yml up -d --wait
LOG="$(mktemp)"
AG_DB_URL="jdbc:postgresql://localhost:${DB_PORT}/agentguard" AG_REDTEAM_CASES=benchmarks/redteam/cases.yaml \
  "$JAVA" -Xmx${APP_HEAP:-512m} -jar agentguard-app/target/agentguard-app-*-exec.jar --server.port="$PORT" > "$LOG" 2>&1 &
APP=$!
trap 'kill $APP 2>/dev/null || true' EXIT
for _ in $(seq 1 90); do
  curl -sf "localhost:$PORT/actuator/health" > /dev/null && break
  kill -0 $APP 2>/dev/null || { cat "$LOG"; exit 1; }
  sleep 2
done
echo "app up (log: $LOG); model $MODEL; commit $SHA"
"$JAVA" -Xmx256m -jar agentguard-cli/target/agentguard-cli.jar redteam run \
  --server "http://localhost:$PORT" --config benchmarks/redteam/mcp.json \
  --cases benchmarks/redteam/cases.yaml --git-sha "$SHA" -o "$OUT" "$@"
