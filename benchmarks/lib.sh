# Shared helpers for benchmark scripts (sourced). Needs Docker, JDK 21+ and built jars.
#   AG_DB_PORT  dev Postgres host port (default 5432)   AG_PORT  app port (default 18080)
#   JAVA        java binary (default java)               APP_HEAP app max heap (default 512m)
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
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
SHA="$(git rev-parse --short HEAD)$(git diff --quiet HEAD -- . ':!benchmarks/results' ':!docs/BENCHMARKS.md' || echo '-dirty')"
CLI=(env "$JAVA" -Xmx256m -jar agentguard-cli/target/agentguard-cli.jar)
PY="${PYTHON:-$(command -v python3 || command -v python)}"

# Starts Postgres and the app on $PORT; stops the app on exit.
start_app() {
  AG_DB_PORT="$DB_PORT" docker compose -f deploy/compose.dev.yml up -d --wait
  APP_LOG="$(mktemp)"
  AG_DB_URL="jdbc:postgresql://localhost:${DB_PORT}/agentguard" "$@" \
    "$JAVA" -Xmx${APP_HEAP:-512m} -jar agentguard-app/target/agentguard-app-*-exec.jar --server.port="$PORT" > "$APP_LOG" 2>&1 &
  APP_PID=$!
  trap 'kill $APP_PID 2>/dev/null || true' EXIT
  for _ in $(seq 1 90); do
    curl -sf "localhost:$PORT/actuator/health" > /dev/null && { echo "app up (log: $APP_LOG); commit $SHA"; return 0; }
    kill -0 $APP_PID 2>/dev/null || { cat "$APP_LOG"; return 1; }
    sleep 2
  done
  echo "app did not become healthy" >&2; return 1
}
