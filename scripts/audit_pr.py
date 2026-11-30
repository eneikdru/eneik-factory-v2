#!/usr/bin/env python3
"""PR audit gate: runs the entity leak guard as a hard blocking step.

Exit codes:
  0 - clean tree, no blocked entity tokens found
  1 - leak detected (blocked hash token present in a scanned file)
  2 - configuration / usage error

The report emitted on a leak names ONLY the hash and the file path. It never
prints the plaintext entity name, because the plaintext must never exist in
the repository in the first place.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Iterable, List, Sequence


DEFAULT_BLOCKLIST = Path("docs/factory-2.0/blocked_hashes.json")
DEFAULT_CATALOGUE = Path("docs/factory-2.0/ONTOLOGY_ENTITIES.json")
SKIP_DIRS = {".git", "node_modules", "target", "build", ".eneik", "__pycache__"}


def load_blocked_hashes(path: Path) -> List[str]:
    """Load the blocked hash list. Accepts either a bare list or {"hashes": [...]}."""
    if not path.exists():
        raise FileNotFoundError(f"blocklist not found: {path}")
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        raw = raw.get("hashes", raw.get("blocked_hashes", []))
    if not isinstance(raw, list):
        raise ValueError(f"blocklist must be a list of hashes: {path}")
    return [str(item).strip().lower() for item in raw if str(item).strip()]


def iter_scannable_files(root: Path) -> Iterable[Path]:
    for candidate in sorted(root.rglob("*")):
        if not candidate.is_file():
            continue
        if any(part in SKIP_DIRS for part in candidate.relative_to(root).parts):
            continue
        yield candidate


def scan_tree(root: Path, blocked_hashes: Sequence[str]) -> List[dict]:
    """Return leak findings as [{"hash": ..., "path": ...}]. Never includes plaintext."""
    findings: List[dict] = []
    if not blocked_hashes:
        return findings
    needles = [h for h in blocked_hashes if h]
    for file_path in iter_scannable_files(root):
        try:
            text = file_path.read_text(encoding="utf-8", errors="ignore").lower()
        except OSError:
            continue
        for needle in needles:
            if needle in text:
                findings.append({
                    "hash": needle,
                    "path": str(file_path.relative_to(root)),
                })
    return findings


def count_catalogue_entities(path: Path) -> int:
    if not path.exists():
        return 0
    raw = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(raw, dict):
        entities = raw.get("entities", [])
    else:
        entities = raw
    return len(entities) if isinstance(entities, list) else 0


def run_audit(root: Path, blocklist: Path, catalogue: Path) -> int:
    blocked = load_blocked_hashes(blocklist)
    findings = scan_tree(root, blocked)
    scanned = count_catalogue_entities(catalogue)
    if findings:
        report = {
            "status": "LEAK_DETECTED",
            "entities_scanned": scanned,
            "matches": len(findings),
            "findings": findings,
        }
        print(json.dumps(report, indent=2, sort_keys=True))
        return 1
    report = {
        "status": "CLEAN",
        "entities_scanned": scanned,
        "matches": 0,
        "findings": [],
    }
    print(json.dumps(report, indent=2, sort_keys=True))
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Entity leak guard PR audit gate")
    parser.add_argument("--root", default=".", help="repository root to scan")
    parser.add_argument("--blocklist", default=str(DEFAULT_BLOCKLIST))
    parser.add_argument("--catalogue", default=str(DEFAULT_CATALOGUE))
    args = parser.parse_args(argv)
    try:
        return run_audit(Path(args.root), Path(args.blocklist), Path(args.catalogue))
    except (FileNotFoundError, ValueError) as exc:
        print(f"audit_pr: configuration error: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
