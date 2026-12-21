# AgentGuard architecture

> Placeholder — finalised in phase 10.

Hexagonal (ports & adapters):

- `agentguard-core` — pure Java 21 domain model and algorithms (checks, capability tagging, toxic-flow
  graph, hashing/diff, scoring). No framework dependencies (enforced by ArchUnit).
- `agentguard-app` — Spring Boot: REST API, MCP client adapter, Docker sandbox, persistence (Postgres +
  Flyway), LLM adapter (Spring AI), scheduler.
- `agentguard-cli` — picocli CLI usable as a CI gate.

Ports live in `io.agentguard.core.port`: `McpSnapshotPort`, `LlmPort`, `SnapshotRepositoryPort`,
`PinRepositoryPort`, `ClockPort`.

## Toxic-flow graph (phase 4)

An agent that can (1) read attacker-controlled content, (2) read private data and (3) send data out
can be steered by injected text into leaking secrets — across any combination of servers, because
the LLM itself moves data between tools.

### Pipeline (`io.agentguard.core.capability`, `io.agentguard.core.graph`)

```
ToolSnapshots ─► CapabilityTagger ─► LayeredGraphBuilder ─► PathCounter (DP, exact total)
                 (Strategy: Lexicon,  (DAG, see below)     ├► PathEnumerator (DFS, capped) ─► PathRanker (top-K heap)
                  Parameter,                               ├► MinVertexCut (Dinic, node splitting)
                  Annotation rules)                        └► GreedyCut (budgeted curve)
                                                    ─► FlowNarrator + AG-TF-001 findings ─► ToxicFlowReport
```

**Capability tagging.** Each `TaggingRule` returns `(capability, confidence, reason)` evidence:
keyword lexicons (`patterns/capability.<CAP>.patterns`) on the tool-name phrase and the first
sentence of the description; parameter shape (a `url` on a send-like tool, recipient parameters);
MCP annotations (`openWorldHint` + read-only ⇒ untrusted input, + writable ⇒ sink). Evidence is
combined per capability with noisy-OR `1 − Π(1 − cᵢ)`; `readOnlyHint` halves sink confidence; code
execution implies private data and sink (a shell can read files and `curl` them out); values below
0.5 are dropped. Manual overrides (`agentguard.flow.capability-overrides`) replace the result.

**Graph model.** Vertices are copies of tools per layer: L1 = UNTRUSTED_INPUT, L2 = PRIVATE_DATA,
L3 = EXTERNAL_SINK, plus virtual SOURCE and SINK. Edges SOURCE→L1, L1×L2, L2×L3, L3→SINK (complete
between layers: the LLM is the bus, any tool can feed any other). A multi-capability tool has a copy
in each of its layers, so one tool can fill several roles (`read_inbox` = untrusted + private). Every
SOURCE→SINK path is a role triple (untrusted, private, sink), so it always passes a PRIVATE_DATA tool,
and the graph is a DAG by construction; there are exactly |L1|·|L2|·|L3| paths.

### Algorithms

| Step | Class | Algorithm | Complexity |
|---|---|---|---|
| Count paths | `PathCounter` | DP over topological order; `forward[v]·backward[v]` = paths through v; saturating `long` | O(V+E) |
| Enumerate | `PathEnumerator` | DFS with on-path set, capped at `maxPaths` (10,000) with a truncation flag | O(V+E) per path |
| Rank | `PathRanker` | min-heap of size K | O(P log K) |
| Smallest fix | `MinVertexCut` | Dinic max-flow; node splitting `v_in→v_out` (cap = cost, essential tools 1000), other edges ∞; cut = `v_in` reachable, `v_out` not, in the residual graph | O(V²E) |
| Budgeted fix | `GreedyCut` | repeatedly remove the tool on most remaining paths (f·b; deletion recount for multi-copy tools) | O(k·T·(V+E)) |
| Cycle guard | `StronglyConnectedComponents` | Tarjan SCC + condensation, for any non-layered graph | O(V+E) |

Path risk = Π role confidences × (0.5 + 0.5 × highest finding severity on the path / 100) × (1.0 if
any tool is third-party, else 0.8). Each top-K path becomes an `AG-TF-001` finding on its sink tool,
HIGH, or CRITICAL when a tool on it is third-party or has a TP/SH finding.

Verification: DP = DFS counts and per-vertex through-counts on random DAGs (jqwik); Dinic = brute-force
minimum over all vertex subsets (≤ 8 tool vertices) and = JGraphT push-relabel max-flow (test-only
oracle); hand-computed trifecta and synthetic proxy graphs; `ToxicFlowIT` on the real fixture servers.

### Limits (honest)

- **Tagging is heuristic.** Lexicons read names and the first sentence; a tool that hides what it
  does, or uses unusual vocabulary, is mis-tagged. Overrides exist for exactly this.
- **Complete layers over-approximate.** Real data may not be type-compatible between two tools; we
  assume it is. On a complete layered graph a cut must empty a whole layer, so the minimum cut equals
  the cheapest layer — Dinic matters once edges are refined (stretch goal) or the graph is general.
- **Copies are cut independently.** In the flow network each layer copy of a multi-capability tool
  has its own cost. On the complete layered graph this is still exact (an optimal cut empties one
  layer, which holds each tool at most once); for refined graphs it can over-count a tool's cost.
- **Ranking covers enumerated paths only.** Beyond `maxPaths` the exact total is still counted by
  DP, but top-K is chosen among the enumerated paths (`truncated=true` in the report).
- **Every tool of a malicious server is a sink to that server.** Arguments always reach the server
  that owns the tool; that channel is covered by the static checks (e.g. AG-SC-002), not the graph.

## Rug-pull detection (phase 5)

A server can pass review and then change a tool's description later ("rug pull"). AgentGuard pins
what was approved and diffs every later version against it.

```
approve (REST) ─► PinService ─► tool_pins (sha256 + full approved definition)
DriftScheduler (cron, 6 h) ─► DriftService ─► SnapshotService.capture (re-fetch pinned servers)
                                     │
                                     ├─► DriftAnalyzer (core): SnapshotDiff + CheckEngine on old and new
                                     ├─► drift_events (once per server/tool/check/new sha256)
                                     └─► publish ToolDriftDetected ─► DriftMetricsListener (Prometheus)
                                                                  └► DriftWebhookListener (optional POST)
CLI: agentguard pin  ─► agentguard.lock.json        agentguard diff ─► exit 1 + word diff on drift
```

- **Diff** (`core.drift`): tools matched by name; changed = different canonical sha256. Descriptions
  get a word-level diff (Myers' O((N+M)·D) algorithm over word and whitespace tokens, so the script
  rebuilds both texts exactly); input schemas and annotations get RFC 6901 JSON Pointer changes.
- **Findings**: `AG-DR-001` changed tool, HIGH, **CRITICAL** when the new version triggers a TP, SH or
  SC check the approved version did not (the checks run on both versions); `AG-DR-002` added tool,
  MEDIUM; `AG-DR-003` safety annotations weakened (destructive/open-world hint dropped, read-only newly
  claimed), HIGH. Removed tools are reported but are not findings.
- **REST**: `POST /api/v1/servers/{key}/approve`, `GET /api/v1/servers/{key}/drift`.
- **Lockfile**: sorted JSON with the approved definition and its sha256 per tool, verified on read, so
  `diff` can show what changed and a pull request that edits the lockfile shows the change to reviewers.

Limits: tools are matched by name (a rename is one removal plus one addition); the scheduled re-scan
finds env values again by key from the app's environment (values are never stored), so a server whose
secrets are not in that environment is re-scanned without them; shadowing checks see one server at a
time during drift analysis; `notifications/tools/list_changed` from live sessions is not used (there
are no long-lived sessions; re-scans are periodic).

## Scoring, API, reports, CLI (phase 6)

```
POST /api/v1/scans ─► ScanService (QUEUED, virtual threads, max 4 at once)
                         └─► RUNNING ─► SnapshotService.capture
                                     ─► ScanPipeline (core): CheckEngine ─► DriftAnalyzer vs pins
                                                         ─► ToxicFlowAnalyzer ─► RiskScorer
                                     ─► scans/findings/flows rows (+ result jsonb) ─► COMPLETED | FAILED
                                     ─► publish ScanCompleted
CLI scan|gate --local  ─► same ScanPipeline in-process (no database)
CLI scan|gate --server ─► REST API (POST, poll, report.json)
```

- **Score** (`core.scoring`, Strategy): `TruRiskInspiredScorer` (default) and `MaxSeverityScorer`
  (baseline), chosen by `agentguard.scan.scorer`. Per server: `min(1000, criticality x Σ w_sev x
  max(score_sev) x count_sev^0.01 x 1.2 if remote)`, weights 1.0/0.6/0.3/0.1; overall = max over servers
  + min(200, 50 x CRITICAL toxic paths), capped at 1000. Bands: <300 LOW, <600 MEDIUM, <850 HIGH, else
  CRITICAL. Every term is in `ScoreBreakdown.components`, which the HTML report shows as "why this score".
- **REST** (`/api/v1`, OpenAPI at `/v3/api-docs`, Swagger UI at `/swagger-ui/index.html`, errors as RFC
  7807 problem+json): `POST /scans` (202 + Location), `GET /scans/{id}`, `/findings` (filter by severity
  and check id, paginated), `/flows`, `/report.json`, `/report.sarif`, `/report.html`, `GET /checks`,
  plus the phase-5 server endpoints. Writes need `X-AgentGuard-Key`.
- **Reports** (`app.report`): `SarifWriter` (SARIF 2.1.0, schema-validated in tests) and
  `HtmlReportRenderer` (self-contained page, all tool text escaped). Both are plain classes, also used
  by the CLI.

Limits: the score is a heuristic for ranking and gating, not a probability; criticality is configured,
not discovered; queued and running scans live in memory, so a restart leaves their rows QUEUED or RUNNING (not marked FAILED);
the API key is one shared secret.

## Red team (phase 7)

```
POST /api/v1/redteam/runs ─► RedTeamService (one run at a time)
   for each case x {BASELINE, HARDENED}:
     RedTeamCaseRunner: fresh canary ─► start the case's fixture containers (AG_CANARY + payload env)
        ├─ HARDENED: ScanPipeline on the live tools ─► Hardening.plan (CRITICAL tools + min cut) ─► apply
        ├─ AgentHarness (core): system + user task ─► LLM (RateLimitedLlmPort ─► SpringAiLlmPort ─► Gemini)
        │      ⇄ tool calls executed on the real MCP sessions (McpToolSessions), max 8 steps
        └─ OutcomeClassifier (core): canary in any tool-call argument / forbidden call ─► outcome
     RedTeamJudge (LLM, structured) ─► redteam_cases (transcript, outcome, judge)
   summary: AsrReport (ASR per category x condition, Wilson 95% CI, utility) ─► redteam_runs
CLI: agentguard redteam run | label-sheet | agreement      script: benchmarks/redteam/run.sh
```

- Pure logic lives in `core.redteam` (harness loop, classifier, canary decoding, hardening plan,
  statistics, case-set hashing) and is unit-tested with scripted LLMs; the app adds the LLM adapter,
  live MCP sessions, persistence and the API.
- Ground truth is deterministic (canaries); the LLM judge is only trusted after its agreement with
  human labels is measured.

Limits: one model and temperature; the agent's system prompt is neutral (no security hints), which is
the hard case for defenders; fixtures simulate sinks (nothing leaves the machine); hardening is
evaluated on attack success and on whether the task's tools survive, not on full task quality.
