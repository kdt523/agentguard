#!/usr/bin/env bash
# Downloads the MCPTox release into benchmarks/data/raw/mcptox (gitignored) and checks the hashes
# recorded in benchmarks/mcptox/manifest.json, so every run measures the same bytes.
set -euo pipefail
cd "$(dirname "$0")/../.."
dir=benchmarks/data/raw/mcptox; mkdir -p "$dir"
base=https://anonymous.4open.science/api/repo/AAAI26-7C02/file
for f in pure_tool.json response_all.json; do
  [[ -s "$dir/$f" ]] || curl -fsS --retry 3 -m 600 -o "$dir/$f" "$base/$f"
done
if [[ -f benchmarks/mcptox/manifest.json ]]; then
  python3 - "$dir" <<'PY'
import hashlib, json, sys, pathlib
d = pathlib.Path(sys.argv[1]); m = json.load(open("benchmarks/mcptox/manifest.json"))
for f, h in m["inputs"].items():
    got = hashlib.sha256((d / f).read_bytes()).hexdigest()
    if got != h:
        sys.exit(f"{f}: sha256 {got} differs from manifest {h} (dataset changed upstream)")
print("MCPTox inputs match the manifest")
PY
fi
