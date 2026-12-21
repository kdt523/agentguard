#!/usr/bin/env bash
# Formats all Java sources with google-java-format (standalone jar; needs JDK >= 21 on PATH).
#   scripts/format.sh           rewrite files in place
#   scripts/format.sh --check   exit 1 and list files that are not formatted (used by CI)
set -euo pipefail
GJF_VERSION=1.37.0
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR="$ROOT/.mvn/tools/google-java-format-$GJF_VERSION.jar"
if [[ ! -f "$JAR" ]]; then
  mkdir -p "$(dirname "$JAR")"
  curl -sSfLo "$JAR" "https://repo1.maven.org/maven2/com/google/googlejavaformat/google-java-format/$GJF_VERSION/google-java-format-$GJF_VERSION-all-deps.jar"
fi
mapfile -d '' FILES < <(find "$ROOT" -path '*/target' -prune -o -name '*.java' -print0)
if [[ "${1:-}" == "--check" ]]; then
  BAD=$(java -jar "$JAR" --dry-run "${FILES[@]}")
  if [[ -n "$BAD" ]]; then
    echo "not formatted (run scripts/format.sh):"
    echo "$BAD"
    exit 1
  fi
  echo "format check passed"
else
  java -jar "$JAR" --replace "${FILES[@]}"
  echo "formatted"
fi
