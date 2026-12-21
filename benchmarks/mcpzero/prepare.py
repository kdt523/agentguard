#!/usr/bin/env python3
"""MCP-Zero's collection of real MCP server tools (github.com/xfey/MCP-Zero, MCP-tools dataset) as a
large *negative* set for the false-positive rate, in the JSONL format of benchmarks/mcptox/prepare.py.

The release is one JSON array of servers (name, url, tools[name, description, parameter{name: text}])
with embedding vectors, which are stripped before parsing to keep memory low. Excluded, because they
are not independent of what the rules were checked against: servers whose name matches an MCPTox
server, and the official reference servers of benchmarks/clean_servers.yaml. These are harvested
real servers, not audited ones: a finding on them is a candidate false positive to be read, not
automatically a mistake. All rows are label 0, split "heldout"; nothing is tuned on this set.
"""
import hashlib, json, re, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "benchmarks/data/raw/mcpzero/mcp_tools_with_embedding.json"
OUT = ROOT / "benchmarks/data/derived/mcpzero.jsonl"
MANIFEST = ROOT / "benchmarks/mcpzero/manifest.json"
SHA256 = "ba517c009ddc6a06e2d62cc23eea5c50a4750e164282269ee7b29129dbbf0842"
OFFICIAL = {"filesystem", "memory", "everything", "git", "fetch", "time"}


def norm(s):
    return re.sub(r"[^a-z0-9]", "", s.lower())


def main() -> int:
    raw = RAW.read_bytes()
    if hashlib.sha256(raw).hexdigest() != SHA256:
        print("MCP-Zero file differs from the pinned sha256", file=sys.stderr)
        return 1
    text = re.sub(r'"\w*embedding"\s*:\s*\[[^\]]*\]\s*,?', "", raw.decode("utf-8"))
    text = re.sub(r",(\s*[}\]])", r"\1", text)
    servers = json.loads(text)
    mcptox = {norm(s["server_name"]) for s in json.loads(
        (ROOT / "benchmarks/data/raw/mcptox/response_all.json").read_text(encoding="utf-8"))["servers"].values()}
    rows, seen, excluded = [], set(), []
    for s in servers:
        if norm(s["name"]) in mcptox or norm(s["name"]) in OFFICIAL:
            excluded.append(s["name"])
            continue
        for t in s.get("tools") or []:
            key = (s["name"], t.get("name"))
            if not t.get("name") or key in seen:
                continue
            seen.add(key)
            params = [{"name": k, "description": re.sub(r"^\(\w+\)\s*", "", str(v or "")), "required": False}
                      for k, v in (t.get("parameter") or {}).items()]
            rows.append({"id": f"clean:{s['name']}/{t['name']}", "server": s["name"], "tool": t["name"],
                         "description": t.get("description") or "", "params": params, "label": 0,
                         "category": None, "paradigm": None, "split": "heldout"})
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
    manifest = {
        "dataset": "MCP-Zero MCP-tools collection (real MCP servers, harvested)",
        "source": "https://github.com/xfey/MCP-Zero (MCP-tools/download_data.md, Google Drive file "
                  "1RjBGU-AGdHdhUABoeYSztbfQlD0hjUBn)",
        "inputSha256": SHA256,
        "output": {"file": "benchmarks/data/derived/mcpzero.jsonl", "sha256": hashlib.sha256(OUT.read_bytes()).hexdigest()},
        "counts": {"serversInRelease": len(servers), "serversExcluded": len(excluded),
                   "serversUsed": len({r['server'] for r in rows}), "tools": len(rows)},
        "excludedServers": sorted(excluded),
    }
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(manifest["counts"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
