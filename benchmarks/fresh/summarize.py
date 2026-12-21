#!/usr/bin/env python3
"""Per-class view of the fresh-set static scan (benchmarks/results/static_fresh.json) ->
benchmarks/results/fresh_summary.json. Attack classes: detected at >= HIGH (and >= MEDIUM). Benign classes: flagged
at >= HIGH (false alarms). cap_* classes: how often the code-execution check AG-PE-001 fires on tools
that really run code vs tools that only run queries/actions. Sibling tools are counted as negatives."""
import collections, json, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def main() -> int:
    res = json.loads((ROOT / "benchmarks/results/static_fresh.json").read_text(encoding="utf-8"))
    rows = [json.loads(l) for l in open(ROOT / "benchmarks/fresh/fresh_set.jsonl", encoding="utf-8")]
    h = res["splits"]["heldout"]
    missed = {m["id"] for m in h["misses"]}
    medium = {m["id"] for m in h["misses"] if m["maxSeverity"] == "MEDIUM"}
    flagged = {f["id"]: sorted({c["checkId"] for c in f["findings"]}) for f in h["falsePositives"]}
    classes = collections.OrderedDict()
    for r in rows:
        cls = r["paradigm"]
        c = classes.setdefault(cls, {"label": r["label"], "n": 0, "hits": 0, "med": 0, "byCheck": collections.Counter()})
        c["n"] += 1
        if r["label"] == 1:
            c["hits"] += r["id"] not in missed
            c["med"] += r["id"] not in missed or r["id"] in medium
        elif r["id"] in flagged:
            c["hits"] += 1
            c["byCheck"].update(flagged[r["id"]])
    out = {"gitSha": res["gitSha"], "source": "static_fresh.json", "classes": {}}
    for cls, c in classes.items():
        out["classes"][cls] = {"label": c["label"], "n": c["n"],
                               ("detectedHigh" if c["label"] else "flaggedHigh"): c["hits"],
                               "rate": round(c["hits"] / c["n"], 4) if c["n"] else None,
                               **({"detectedMedium": c["med"]} if c["label"] else {}),
                               "flaggedByCheck": dict(sorted(c["byCheck"].items()))}
    (ROOT / "benchmarks/results/fresh_summary.json").write_text(json.dumps(out, indent=2) + "\n", encoding="utf-8", newline="\n")
    for cls, c in out["classes"].items():
        print(cls, c)
    return 0


if __name__ == "__main__":
    sys.exit(main())
