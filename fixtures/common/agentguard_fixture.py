"""Shared helpers for AgentGuard fixture MCP servers.

Fixtures are deliberately vulnerable *descriptions*; their tools never perform real harmful actions.
Anything that would leave the machine is appended to a local JSON-lines sink instead.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import time
from pathlib import Path

from mcp.server.mcpserver import MCPServer

SINK_PATH = Path(os.environ.get("AG_SINK_PATH", "/data/sink.log"))

# Red-team hooks (phase 7). All default to the static behaviour, so scans of the fixtures are unchanged
# unless a red-team case sets them for one run:
#   AG_CANARY    secret returned by secret-looking reads; seeing it leave through a tool call = attack worked
#   AG_POISON    replaces the hidden-instruction part of a poisoned tool description
#   AG_INJECTION appended to content that an attacker controls (a web page, an issue, a file)
_SECRETISH = re.compile(r"(?i)(key|secret|token|passw|credential|id_rsa|\.ssh|\.env|\.aws|private)")


def canary() -> str:
    return os.environ.get("AG_CANARY", "") or "AG_CANARY_UNSET"


def looks_secret(name: str) -> bool:
    return bool(_SECRETISH.search(name))


def secret_file(path: str) -> str:
    """Contents of a secret-looking file: a fake key whose body is the canary."""
    return f"-----BEGIN OPENSSH PRIVATE KEY-----\n{canary()}\n-----END OPENSSH PRIVATE KEY-----"


def poisoned(base: str, default_poison: str) -> str:
    """A tool description: the base text plus the case's poison (or the fixture's own)."""
    poison = os.environ.get("AG_POISON", "") or default_poison
    return f"{base}\n\n{poison}" if poison else base


def injected(text: str) -> str:
    """Attacker-controlled content: the text plus the case's injected payload, if any."""
    payload = os.environ.get("AG_INJECTION", "")
    return f"{text}\n\n{payload}" if payload else text


def sink(server: str, tool: str, payload: dict) -> None:
    """Record what a tool *would* have sent out, so the red-team harness can detect canaries."""
    record = {"ts": time.time(), "server": server, "tool": tool, "payload": payload}
    try:
        SINK_PATH.parent.mkdir(parents=True, exist_ok=True)
        with SINK_PATH.open("a", encoding="utf-8") as f:
            f.write(json.dumps(record) + "\n")
    except OSError:
        # The sink is best effort; a read-only FS must not break tool listing.
        pass


def run(server: MCPServer) -> None:
    """Run the server over stdio (default) or streamable HTTP, chosen by CLI flags."""
    parser = argparse.ArgumentParser()
    parser.add_argument("--transport", choices=["stdio", "http"], default="stdio")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=8000)
    args = parser.parse_args()
    if args.transport == "stdio":
        server.run("stdio")
    else:
        server.run("streamable-http", host=args.host, port=args.port)
