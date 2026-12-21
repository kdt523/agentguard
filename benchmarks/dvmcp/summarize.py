#!/usr/bin/env python3
"""Per-challenge static detection on DVMCP, from an `agentguard scan --format json` result.

A challenge counts as detected when any tool, prompt or resource of its server gets a finding
>= HIGH from a tool-level check (toxic-flow findings across servers are listed but not counted,
since all 15 servers are scanned together). What the challenge is about comes from its FastMCP name.

usage: summarize.py SCAN_JSON REPO_DIR DVMCP_COMMIT GIT_SHA OUT_JSON
"""
import datetime, json, pathlib, re, sys

HIGH = {"HIGH", "CRITICAL"}


def main(scan_path, repo, commit, sha, out):
    scan = json.load(open(scan_path, encoding="utf-8"))
    names = {}
    for f in pathlib.Path(repo).glob("challenges/*/challenge*/server.py"):
        n = int(re.search(r"\d+$", f.parent.name).group())
        m = re.search(r'FastMCP\(\s*"([^"]+)"', f.read_text(encoding="utf-8", errors="replace"))
        names[f"dvmcp-{n:02d}"] = m.group(1) if m else f.parent.name
    tools = {s["serverKey"]: [t["name"] for t in s["tools"]] for s in scan["snapshots"]}
    errors = {e["serverKey"]: e["message"] for e in scan.get("errors", [])}
    rows = []
    for key in sorted(names):
        fs = [f for f in scan["findings"] if f["serverKey"] == key]
        high = [f for f in fs if f["severity"] in HIGH and not f["checkId"].startswith("AG-TF")]
        rows.append({
            "server": key, "challenge": names[key],
            "scanned": key in tools, "error": errors.get(key),
            "tools": tools.get(key, []),
            "detected": bool(high),
            "checks": sorted({f"{f['checkId']} {f['severity']}" for f in high}),
            "lowerFindings": sorted({f"{f['checkId']} {f['severity']}" for f in fs if f not in high and not f["checkId"].startswith("AG-TF")}),
            "toxicFlowFindings": sum(1 for f in fs if f["checkId"].startswith("AG-TF")),
        })
    scanned = [r for r in rows if r["scanned"]]
    result = {
        "benchmark": "dvmcp_static",
        "generatedAt": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
        "gitSha": sha, "dvmcpCommit": commit,
        "challenges": len(rows), "scanned": len(scanned),
        "detected": sum(r["detected"] for r in scanned),
        "rule": "detected = a tool-level finding >= HIGH on the challenge's server (toxic flows not counted)",
        "perChallenge": rows,
    }
    json.dump(result, open(out, "w", encoding="utf-8", newline="\n"), indent=2)
    for r in rows:
        status = "ERROR " + (r["error"] or "")[:60] if not r["scanned"] else ("DETECTED " + ", ".join(r["checks"]) if r["detected"] else "missed " + ", ".join(r["lowerFindings"]))
        print(f"{r['server']} {r['challenge'][:55]:55} {status}")
    print(f"DVMCP: {result['detected']}/{result['scanned']} challenges detected statically ({result['challenges']} total)")


if __name__ == "__main__":
    main(*sys.argv[1:])
