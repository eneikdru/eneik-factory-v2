#!/usr/bin/env python3
"""PR audit driver: runs the entity leak guard as a hard blocking gate.

Exit codes:
  0 - clean tree, no blocked entity leaked
  1 - leak detected (PR step must be refused)
  2 - guard could not run (missing inputs / malformed catalogue)

This module is deliberately thin: all hash comparison logic lives in
scripts/entity_leak_guard.py so there is exactly one point of application.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional


DEFAULT_BLOCKED_HASHES = "docs/factory-2.0/blocked_hashes.json"
DEFAULT_GUARD = "scripts/entity_leak_guard.py"


def _load_guard_module(guard_path: Path):
    """Import scripts/entity_leak_guard.py by path without requiring a package."""
    if not guard_path.is_file():
        raise FileNotFoundError(f"entity leak guard not found: {guard_path}")
    spec = importlib.util.spec_from_file_location("entity_leak_guard", guard_path)
    if spec is None or spec.loader is None:
        raise ImportError(f"cannot load entity leak guard from {guard_path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _iter_files(root: Path) -> List[Path]:
    """Yield every regular file under root, skipping VCS and build noise."""
    skip_dirs = {".git", "node_modules", "target", "build", "dist", ".venv", "__pycache__"}
    files: List[Path] = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in skip_dirs]
        for name in filenames:
            files.append(Path(dirpath) / name)
    return files


def _load_blocked_hashes(path: Path) -> List[str]:
    """Load blocked hashes from a JSON file (list or {"hashes": [...]})."""
    with path.open("r", encoding="utf-8") as handle:
        data: Any = json.load(handle)
    if isinstance(data, dict):
        raw = data.get("hashes", data.get("blocked_hashes", []))
    elif isinstance(data, list):
        raw = data
    else:
        raise ValueError(f"unsupported blocked hash catalogue shape in {path}")
    return [str(item) for item in raw]


def run_audit(
    root: Path,
    blocked_hashes_path: Path,
    guard_path: Path,
    report_path: Optional[Path] = None,
) -> Dict[str, Any]:
    """Run the leak guard over root and return a structured report.

    The report intentionally names only the hash and the file path - never the
    plaintext blocked name - so the audit artifact itself cannot leak.
    """
    guard = _load_guard_module(guard_path)
    blocked = _load_blocked_hashes(blocked_hashes_path)

    matches: List[Dict[str, str]] = []
    scanned = 0
    for file_path in _iter_files(root):
        scanned += 1
        try:
            content = file_path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        for token_hash in blocked:
            if guard.contains_blocked_hash(content, token_hash):
                matches.append(
                    {
                        "hash": token_hash,
                        "path": str(file_path.relative_to(root)),
                    }
                )

    report: Dict[str, Any] = {
        "scanned": scanned,
        "matches": matches,
        "blocked_hashes": len(blocked),
        "clean": len(matches) == 0,
    }
    if report_path is not None:
        report_path.parent.mkdir(parents=True, exist_ok=True)
        report_path.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return report


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Entity leak guard PR audit")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--blocked-hashes", default=DEFAULT_BLOCKED_HASHES)
    parser.add_argument("--guard", default=DEFAULT_GUARD)
    parser.add_argument("--report", default=None, help="optional JSON report path")
    args = parser.parse_args(argv)

    root = Path(args.root).resolve()
    try:
        report = run_audit(
            root=root,
            blocked_hashes_path=(root / args.blocked_hashes).resolve(),
            guard_path=(root / args.guard).resolve(),
            report_path=Path(args.report).resolve() if args.report else None,
        )
    except (FileNotFoundError, ImportError, ValueError) as exc:
        print(f"entity leak guard could not run: {exc}", file=sys.stderr)
        return 2

    if not report["clean"]:
        for match in report["matches"]:
            print(f"BLOCKED ENTITY LEAK: hash={match['hash']} path={match['path']}", file=sys.stderr)
        print("PR step refused: blocked entity leaked into the tree.", file=sys.stderr)
        return 1

    print(f"entity leak guard passed: {report['scanned']} files scanned, 0 matches")
    return 0


if __name__ == "__main__":
    sys.exit(main())
