# AgentGuard

AI agents get "tools" from MCP servers. A malicious or careless server can hide instructions in tool
descriptions (tool poisoning), silently change a tool after it was approved (rug pull), hijack another
server's tools (shadowing), or expose dangerous combinations of tools that let an attacker steal data
(toxic flows). AgentGuard connects to MCP servers, fetches their tools, runs static checks, builds a
capability graph to find toxic data-flow paths, pins tool definitions to detect rug pulls, red-teams a
simulated agent with LLM-generated attacks, and produces a TruRisk-inspired risk score with fixes, via a
REST API, a CLI (CI gate), and HTML/SARIF reports.

**Status: under construction.** Phases 0–6 complete (build, fixture MCP servers, MCP connector and
snapshots, 18 static checks, toxic-flow graph with minimum cut, rug-pull pinning and drift detection,
risk scoring, REST API, SARIF/HTML reports and the CLI gate).

## CLI

```bash
agentguard scan --config mcp.json [--local | --server URL] [--format table|json|sarif|html] [-o out]
agentguard gate --config mcp.json --fail-on HIGH [--max-score 600] [--lock agentguard.lock.json]
agentguard pin  --config mcp.json [-o agentguard.lock.json]
agentguard diff --config mcp.json --lock agentguard.lock.json
```

Exit codes: 0 pass, 1 policy violation or drift, 2 usage error, 3 a server could not be scanned.
`--server` mode and the REST API's write endpoints need the API key (`AG_API_KEY`, sent as
`X-AgentGuard-Key`); without it configured, the server refuses writes.

## Build

Requires JDK 21+ and Docker (for integration tests).

```bash
./mvnw verify                                        # unit + integration tests + coverage
docker compose -f deploy/compose.dev.yml up -d       # local Postgres
```

## License

MIT — see [LICENSE](LICENSE).
