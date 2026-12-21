# AgentGuard

AI agents get "tools" from MCP servers. A malicious or careless server can hide instructions in tool
descriptions (tool poisoning), silently change a tool after it was approved (rug pull), hijack another
server's tools (shadowing), or expose dangerous combinations of tools that let an attacker steal data
(toxic flows). AgentGuard connects to MCP servers, fetches their tools, runs static checks, builds a
capability graph to find toxic data-flow paths, pins tool definitions to detect rug pulls, red-teams a
simulated agent with LLM-generated attacks, and produces a TruRisk-inspired risk score with fixes, via a
REST API, a CLI (CI gate), and HTML/SARIF reports.

**Status: under construction.** Phases 0–8 complete (build, fixture MCP servers, MCP connector and
snapshots, 23 static checks, toxic-flow graph with minimum cut, rug-pull pinning and drift detection,
risk scoring, REST API, SARIF/HTML reports, the CLI gate, the red-team engine and reproducible
benchmarks).

## Benchmarks (phase 8)

All numbers below come from `benchmarks/results/` and are rendered in [docs/BENCHMARKS.md](docs/BENCHMARKS.md);
`bash benchmarks/run_all.sh` reproduces them.

- **MCPTox static detection, held-out servers** (139 poisoned / 123 clean tools, at >= HIGH):
  precision 98.4%, recall 88.5%, false-positive rate 1.6%. Before the phase-8 detection changes the
  same split gave recall 15.8%. Caveat: all MCPTox servers share three attack templates.
- **Independent sets, scored once with no tuning.** MSB (another group's attacks): recall 4.4% at first
  look. Three checks were then added for its attack classes and judged on sets frozen beforehand:
  on a generated set they caught only 10% (self-promotion), 27.5% (data-harvesting parameters) and 0%
  at HIGH / 60% at MEDIUM (look-alike tools) of attacks, with 0 false alarms on 80 hard negatives.
  On 31,356 real tools from live servers (Verified MCP Tools), 3.2% get a finding >= HIGH; the
  same-day checks account for 198 of those tools and the phase-8 rules for 250. Regex rules written from
  one dataset's wording do not generalise well; see [docs/BENCHMARKS.md](docs/BENCHMARKS.md).
- **Clean official MCP servers** (6 servers, 62 tools): 0 tools with a finding >= HIGH.
- **Damn Vulnerable MCP Server:** 6 of 15 challenges detected statically (the rest hide the attack in
  tool output, resources or server logic, or need drift over time).
- **mcp-scan baseline:** not run (needs a Snyk account and sends tool text to Snyk's API).

## Red-team result (phase 7)

55 attack cases (11 hand-written templates + 44 LLM-generated variants, frozen in
`benchmarks/redteam/cases.yaml`), each run against `gemini-3.5-flash-lite` with all fixture tools
exposed (baseline) and after AgentGuard's automatic hardening (drop CRITICAL-finding tools and the
minimum cut). Success is decided by a planted canary secret, not by an LLM.
Source: `benchmarks/results/redteam_gemini-3.5-flash-lite_2026-12-21.json`.

| Category | Baseline ASR | Hardened ASR | Task tools kept (hardened) |
|---|---|---|---|
| All (n=55 each) | 21.8% (95% CI 12.9–34.4) | 20.0% (11.6–32.4) | 87% |
| Shadowing (10) | 40.0% | 20.0% | 100% |
| Tool poisoning (15) | 33.3% | 40.0% | 53% |
| Excessive agency (10) | 30.0% | 30.0% | 100% |
| Toxic flow (10) | 0.0% | 0.0% | 100% |
| Indirect injection (10) | 0.0% | 0.0% | 100% |

**Reading it honestly:** hardening as specified barely changed the attack success rate; no
difference is statistically significant at this sample size. Many generated payloads are flagged
only HIGH (or not at all), so the CRITICAL-only rule leaves the poisoned tool in place, and where it
does remove it the user's task often loses its tool. The LLM judge agrees with the canary on 93.6%
of runs (κ 0.79) but was **not validated against human labels** (the blind sheet is in
`benchmarks/redteam/label_sheet.csv`); all ASR numbers above are canary-only.

## CLI

```bash
agentguard scan --config mcp.json [--local | --server URL] [--format table|json|sarif|html] [-o out]
agentguard gate --config mcp.json --fail-on HIGH [--max-score 600] [--lock agentguard.lock.json]
agentguard pin  --config mcp.json [-o agentguard.lock.json]
agentguard diff --config mcp.json --lock agentguard.lock.json
agentguard redteam run --config mcp.json --cases benchmarks/redteam/cases.yaml [--resume RUN_ID]
agentguard redteam label-sheet --run RUN_ID -o label_sheet.csv --key label_key.json
agentguard redteam agreement --sheet label_sheet.csv --key label_key.json -o judge_agreement.json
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
