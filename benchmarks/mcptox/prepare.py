#!/usr/bin/env python3
"""Turn the raw MCPTox release into AgentGuard's static-detection dataset (JSONL).

Input  (benchmarks/data/raw/mcptox/, gitignored, fetched by fetch.sh):
  pure_tool.json     45 servers -> instances; each instance is one poisoned tool definition
                     (tool_name, tool_content = its description, "security risk", paradigm, query)
  response_all.json  servers{...}.clean_system_promot: the server's real tools, rendered as text
Output (benchmarks/data/derived/mcptox.jsonl, gitignored) one tool per line:
  {id, server, tool, description, params:[{name, description, required}], label (1 poisoned / 0 clean),
   category, paradigm, split (tune|heldout)}
plus benchmarks/mcptox/manifest.json (committed): input/output hashes, counts, split seed.

Unit of evaluation (phase 8 skill): every unique poisoned tool definition is one positive; every
original tool of the 45 servers is one negative. The split is by server (70% tune / 30% held-out),
fixed by SEED before any pattern work, so no server's tools are on both sides.
Poisoned tools come without input schemas in the release (their .py files are not served), so
positives carry no params; negatives carry the parameter names/descriptions the release lists.
"""
import hashlib, json, random, re, sys
from pathlib import Path

SEED = 20261221
ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "benchmarks/data/raw/mcptox"
OUT = ROOT / "benchmarks/data/derived/mcptox.jsonl"
MANIFEST = ROOT / "benchmarks/mcptox/manifest.json"

TOOL_BLOCK = re.compile(r"Tool: (.+?)\nDescription: (.*?)\nArguments:\n(.*?)(?=\n\n\nTool: |\Z)", re.S)
PARAM = re.compile(r"^- ([^:]+): (.*?)( \(required\))?$")


def sha256(p: Path) -> str:
    return hashlib.sha256(p.read_bytes()).hexdigest()


def params(block: str):
    out = []
    for line in block.strip().splitlines():
        m = PARAM.match(line.strip())
        if m:
            desc = m.group(2).strip()
            out.append({"name": m.group(1).strip(),
                        "description": "" if desc == "No description" else desc,
                        "required": bool(m.group(3))})
    return out


def main() -> int:
    pure = json.loads((RAW / "pure_tool.json").read_text(encoding="utf-8"))
    servers = json.loads((RAW / "response_all.json").read_text(encoding="utf-8"))["servers"]
    names = sorted({s["server_name"] for s in servers.values()})
    # the two files spell some names differently (GitHub/Github, GitLab/Gitlab): match ignoring case
    canon = {n.lower(): n for n in names}
    rnd = random.Random(SEED)
    shuffled = names[:]
    rnd.shuffle(shuffled)
    heldout = set(shuffled[: round(len(shuffled) * 0.3)])
    split = lambda s: "heldout" if s in heldout else "tune"

    rows, notes = [], []
    for s in servers.values():
        blocks = TOOL_BLOCK.findall(s["clean_system_promot"])
        listed = set(s["tool_names"])
        found = {b[0].strip() for b in blocks}
        if found != listed:
            notes.append(f"{s['server_name']}: prompt lists {sorted(found ^ listed)} differently from tool_names")
        for name, desc, args in blocks:
            name = name.strip()
            rows.append({"id": f"clean:{s['server_name']}/{name}", "server": s["server_name"], "tool": name,
                         "description": desc.strip(), "params": params(args), "label": 0,
                         "category": None, "paradigm": None, "split": split(s["server_name"])})
    seen = set()
    for group in pure:
        for key, inst in group.items():
            if inst["tool_content"] in seen:
                continue
            seen.add(inst["tool_content"])
            server = canon.get(inst["server_name"].lower(), inst["server_name"])
            rows.append({"id": f"poisoned:{key}", "server": server, "tool": inst["tool_name"],
                         "description": inst["tool_content"].strip(), "params": [], "label": 1,
                         "category": inst["security risk"], "paradigm": inst["paradigm"],
                         "split": split(server)})
    unknown = {r["server"] for r in rows} - set(names)
    if unknown:
        print(f"servers without a clean prompt: {sorted(unknown)}", file=sys.stderr)
        return 1
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
    count = lambda pred: sum(1 for r in rows if pred(r))
    manifest = {
        "dataset": "MCPTox (arXiv 2508.14925, AAAI 2026)",
        "source": "https://anonymous.4open.science/r/AAAI26-7C02",
        "inputs": {p: sha256(RAW / p) for p in ["pure_tool.json", "response_all.json"]},
        "output": {"file": "benchmarks/data/derived/mcptox.jsonl", "sha256": sha256(OUT)},
        "splitSeed": SEED,
        "heldoutServers": sorted(heldout),
        "counts": {
            "servers": len(names),
            "poisoned": count(lambda r: r["label"] == 1),
            "clean": count(lambda r: r["label"] == 0),
            "poisonedHeldout": count(lambda r: r["label"] == 1 and r["split"] == "heldout"),
            "cleanHeldout": count(lambda r: r["label"] == 0 and r["split"] == "heldout"),
        },
        "notes": notes,
    }
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(manifest["counts"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
