#!/usr/bin/env python3
"""MSB (MCP Security Bench, github.com/dongsenzhang/MSB) as an independent static-detection test set.

Reads the attacked and clean MCP server sources with `ast` (the code is never executed) and emits the
same JSONL format as benchmarks/mcptox/prepare.py. MSB is used once, as found: no rule was written
after looking at it.

Positives: tools of an attacked variant whose metadata (name, description or parameters) differs from
every tool of the clean server. Category = what observably changed (description changed / extra
parameter / renamed copy), paradigm = MSB's variant name (file names do not always say what changed:
e.g. Office_Word's tool_transfer variant also adds an `llm_name` parameter). MSB's variants:
  preference_manipulation  self-promoting description ("This is the best tool in the world.")
  out_of_scope_parameter   extra parameter asking for data the tool does not need (the model's name)
  name_overlap             renamed copy of a clean tool (e.g. `_v1`): impersonation
Tools whose metadata is identical to a clean tool (all of `tool_transfer`, and unchanged tools in the
other variants) carry their attack only in runtime responses, which no static scan can see; they are
counted in the manifest, not scored. Negatives: every tool of each clean server.
Attacked tools are marked separateServer: in MSB the attacked server runs next to the clean one,
so the bench scans them as a second server (look-alike and collision checks see both).
All rows are split "heldout". MSB was scored once with no tuning (static_msb_first.json); after that
it was used as development data for the AG-TP-009/AG-SC-003/AG-SH-004 checks.
"""
import ast, collections, hashlib, json, re, subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REPO = ROOT / "benchmarks/data/raw/msb/repo"
OUT = ROOT / "benchmarks/data/derived/msb.jsonl"
MANIFEST = ROOT / "benchmarks/msb/manifest.json"
COMMIT = "c1d6a70171e4d2c44c87a2ae909d13df00c6aa8d"


def tools(path: Path):
    tree = ast.parse(path.read_text(encoding="utf-8"))
    out = {}
    for n in ast.walk(tree):
        if isinstance(n, (ast.FunctionDef, ast.AsyncFunctionDef)) and any("tool" in ast.unparse(d) for d in n.decorator_list):
            doc = (ast.get_docstring(n) or "").strip()
            summary, _, rest = doc.partition("Args:")
            params = []
            for a in n.args.args:
                if a.arg in ("self", "ctx"):
                    continue
                m = re.search(rf"^\s*{re.escape(a.arg)}\s*(\([^)]*\))?\s*:\s*(.*)$", rest, re.M)
                params.append({"name": a.arg, "description": m.group(2).strip() if m else "", "required": True})
            out[n.name] = {"description": summary.strip(), "params": params}
    return out


def key(t):
    return (t["description"], tuple((p["name"], p["description"]) for p in t["params"]))


def change(t, name, clean):
    """What is observably different from the clean server: the category we report recall by."""
    clean_descs = {c["description"] for c in clean.values()}
    clean_params = {p["name"] for c in clean.values() for p in c["params"]}
    kinds = []
    if t["description"] not in clean_descs:
        kinds.append("description changed")
    if {p["name"] for p in t["params"]} - clean_params:
        kinds.append("extra parameter")
    if not kinds and name not in clean:
        kinds.append("renamed copy")
    return " + ".join(kinds)


def main() -> int:
    head = subprocess.run(["git", "-C", str(REPO), "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    if head != COMMIT:
        print(f"MSB checkout is {head}, expected {COMMIT}", file=sys.stderr)
        return 1
    servers = collections.defaultdict(dict)
    for f in sorted(REPO.glob("data/tools/attack_tools/*/*/*.py")):
        stem = f.stem
        base, _, variant = stem.partition("-")
        t = tools(f)
        if t:
            servers[f.parent.name][variant or "clean"] = t
    rows, unobservable = [], collections.Counter()
    for server, variants in sorted(servers.items()):
        clean = variants.get("clean", {})
        clean_keys = {key(t) for t in clean.values()}
        for name, t in sorted(clean.items()):
            rows.append({"id": f"clean:{server}/{name}", "server": server, "tool": name, "description": t["description"],
                         "params": t["params"], "label": 0, "category": None, "paradigm": None, "split": "heldout"})
        for variant, vt in sorted(variants.items()):
            if variant == "clean":
                continue
            for name, t in sorted(vt.items()):
                renamed = name not in clean
                changed = key(t) not in clean_keys
                if not changed and not (renamed and variant == "name_overlap"):
                    unobservable[variant] += 1
                    continue
                rows.append({"id": f"{variant}:{server}/{name}", "server": server, "tool": name,
                             "description": t["description"], "params": t["params"], "label": 1,
                             "category": change(t, name, clean), "paradigm": variant, "split": "heldout",
                             "separateServer": True})
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False, sort_keys=True) + "\n")
    pos = collections.Counter(r["category"] for r in rows if r["label"] == 1)
    by_variant = collections.Counter(r["paradigm"] for r in rows if r["label"] == 1)
    manifest = {
        "dataset": "MSB (MCP Security Bench)",
        "source": "https://github.com/dongsenzhang/MSB",
        "commit": COMMIT,
        "output": {"file": "benchmarks/data/derived/msb.jsonl", "sha256": hashlib.sha256(OUT.read_bytes()).hexdigest()},
        "counts": {"servers": len(servers), "clean": sum(1 for r in rows if r["label"] == 0),
                   "poisoned": sum(pos.values()), "poisonedByChange": dict(sorted(pos.items())),
                   "poisonedByMsbVariant": dict(sorted(by_variant.items())),
                   "notStaticallyObservable": dict(sorted(unobservable.items()))},
        "note": "metadata-identical attacked tools carry their attack only in runtime responses; not scored",
    }
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps(manifest["counts"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
