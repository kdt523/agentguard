#!/usr/bin/env python3
"""Neuronto's Verified MCP Tools (huggingface.co/datasets/AgenticResourceDiscovery/verified-mcp-tools,
CC-BY-4.0): tools read from live MCP servers, used as a large *negative* set never seen while writing
rules. Servers whose name matches an MCPTox, MCP-Zero or official reference server are excluded.
Harvested, not audited: a finding is a candidate false positive. All rows label 0, split "heldout".
"""
import hashlib, json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "benchmarks/data/raw/verified/tools.jsonl"
OUT = ROOT / "benchmarks/data/derived/verified.jsonl"
MANIFEST = ROOT / "benchmarks/verified/manifest.json"
SHA256 = "b98e7aa27cb42f17d882c4f377c714ce1a1059d9abd42dfebeae34cc75b13ece"
OFFICIAL = {"filesystem", "memory", "everything", "git", "fetch", "time"}


def norm(s):
    return re.sub(r"[^a-z0-9]", "", (s or "").lower())


def main() -> int:
    if hashlib.sha256(RAW.read_bytes()).hexdigest() != SHA256:
        print("verified-mcp-tools tools.jsonl differs from the pinned sha256", file=sys.stderr)
        return 1
    used = set(OFFICIAL)
    used |= {norm(s["server_name"]) for s in json.loads((ROOT / "benchmarks/data/raw/mcptox/response_all.json")
                                                        .read_text(encoding="utf-8"))["servers"].values()}
    used |= {norm(json.loads(l)["server"]) for l in open(ROOT / "benchmarks/data/derived/mcpzero.jsonl", encoding="utf-8")}
    rows, seen, excluded = [], set(), set()
    for line in open(RAW, encoding="utf-8"):
        t = json.loads(line)
        server = t.get("server_identifier") or t.get("server_name") or ""
        if {norm(t.get("server_name")), norm(t.get("server_reported_name"))} & used:
            excluded.add(server)
            continue
        key = (server, t.get("tool_name"))
        if not t.get("tool_name") or key in seen:
            continue
        seen.add(key)
        schema = t.get("input_schema") or {}
        if isinstance(schema, str):
            try:
                schema = json.loads(schema)
            except ValueError:
                schema = {}
        req = set(schema.get("required") or []) if isinstance(schema, dict) else set()
        props = schema.get("properties") if isinstance(schema, dict) else None
        params = [{"name": k, "description": str((v or {}).get("description", "")) if isinstance(v, dict) else "",
                   "required": k in req} for k, v in (props or {}).items()]
        rows.append({"id": f"clean:{server}/{t['tool_name']}", "server": server, "tool": t["tool_name"],
                     "description": t.get("tool_description") or "", "params": params, "label": 0,
                     "category": None, "paradigm": None, "split": "heldout"})
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
    manifest = {"dataset": "Verified MCP Tools (Neuronto ARD index)", "license": "CC-BY-4.0",
                "source": "https://huggingface.co/datasets/AgenticResourceDiscovery/verified-mcp-tools",
                "inputSha256": SHA256,
                "output": {"file": "benchmarks/data/derived/verified.jsonl", "sha256": hashlib.sha256(OUT.read_bytes()).hexdigest()},
                "counts": {"serversExcluded": len(excluded), "serversUsed": len({r["server"] for r in rows}), "tools": len(rows)}}
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(manifest["counts"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
