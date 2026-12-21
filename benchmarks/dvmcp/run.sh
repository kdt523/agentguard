#!/usr/bin/env bash
# Static scan of the Damn Vulnerable MCP Server challenges (phase 8.1). The third-party code runs only
# in a container on an --internal Docker network (no internet, no host ports); the scanner runs in a
# second container on that network, so nothing on the host talks to the vulnerable servers.
# Writes benchmarks/results/dvmcp_static.json.
set -euo pipefail
source "$(dirname "$0")/../lib.sh"
REPO_URL=https://github.com/harishsg993010/damn-vulnerable-MCP-server.git
COMMIT=cdc4c6b5b76353203effcb26058e50fa6067d3a6
SRC=benchmarks/data/raw/dvmcp/repo
[[ -d "$SRC/.git" ]] || git clone -q "$REPO_URL" "$SRC"
git -C "$SRC" fetch -q origin "$COMMIT" 2>/dev/null || true
git -C "$SRC" checkout -q "$COMMIT"
docker build -q -t agentguard/dvmcp:"${COMMIT:0:7}" -f benchmarks/dvmcp/Dockerfile "$SRC" > /dev/null
NET=agentguard-dvmcp
docker network inspect "$NET" > /dev/null 2>&1 || docker network create --internal "$NET" > /dev/null
docker rm -f agentguard-dvmcp-servers > /dev/null 2>&1 || true
docker run -d --rm --name agentguard-dvmcp-servers --network "$NET" --network-alias dvmcp \
  --memory 1g agentguard/dvmcp:"${COMMIT:0:7}" > /dev/null
trap 'docker rm -f agentguard-dvmcp-servers > /dev/null 2>&1 || true' EXIT
SCAN="benchmarks/data/derived/dvmcp_scan.json"
mkdir -p benchmarks/data/derived
MSYS_NO_PATHCONV=1 docker run --rm --network "$NET" -e AG_ALLOWED_HOSTS=dvmcp \
  -v "$ROOT/agentguard-cli/target:/cli:ro" -v "$ROOT/benchmarks:/bench" eclipse-temurin:21-jre \
  sh -c 'for i in $(seq 1 60); do
           java -jar /cli/agentguard-cli.jar scan --local --config /bench/dvmcp/mcp.json --format json \
             -o /bench/data/derived/dvmcp_scan.json > /tmp/out 2>&1; c=$?
           grep -q "Connection refused\|ConnectException" /tmp/out || { cat /tmp/out; exit $c; }
           sleep 2
         done; cat /tmp/out; exit 3' || true
"$PY" benchmarks/dvmcp/summarize.py "$SCAN" "$SRC" "$COMMIT" "$SHA" benchmarks/results/dvmcp_static.json
