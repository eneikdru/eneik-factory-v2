#!/usr/bin/env python3
"""Entity leak guard: blind SHA-256 anonymisation gate.

Scans the repository for real entity names that must never appear in code,
prompts, logs or context. The guard is a *blocking* stage: any detected leak
causes a non-zero exit code, which aborts the surrounding build/verification
run.

Design notes (BARCAN-TAG-05):
- Deterministic: the same tree always yields the same verdict (no time, no
  randomness).
- Idempotent: re-running on an unchanged tree produces the same result.
- Explicitly warns when disabled, so anonymisation is never silently
  unenforced.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import sys
from pathlib import Path

# Blind SHA-256 hashes of the forbidden real entity names.
# The plaintext names are intentionally NOT present in this file: only their
# digests are, so the guard itself cannot leak what it protects.
FORBIDDEN_NAME_HASHES = {
    # Populated by the operator from the canonical entity registry.
    # Each entry is a lowercase hex SHA-256 digest of a forbidden name.
}

SKIP_DIRS = {
    ".git",
    ".eneik",
    "target",
    "node_modules",
    "build",
    "dist",
    ".idea",
    ".vscode",
}

SCAN_EXTENSIONS = {
    ".java",
    ".kt",
    ".py",
    ".js",
    ".ts",
    ".svelte",
    ".md",
    ".txt",
    ".yml",
    ".yaml",
    ".json",
    ".properties",
    ".xml",
    ".sql",
    ".sh",
}


def _sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _iter_files(root: Path):
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            path = Path(dirpath) / name
            if path.suffix.lower() in SCAN_EXTENSIONS:
                yield path


def scan(root: Path) -> tuple[int, list[str]]:
    """Return (scanned_count, violations)."""
    scanned = 0
    violations: list[str] = []
    for path in _iter_files(root):
        scanned += 1
        try:
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError as exc:
            violations.append(f"{path}: unreadable ({exc})")
            continue
        for token in text.split():
            cleaned = token.strip(".,;:()[]{}\"'`<>")
            if not cleaned:
                continue
            if _sha256(cleaned) in FORBIDDEN_NAME_HASHES:
                violations.append(f"{path}: forbidden entity name detected")
    return scanned, violations


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Entity leak guard")
    parser.add_argument("--scan-dir", required=True)
    parser.add_argument("--enabled", default="true")
    args = parser.parse_args(argv)

    enabled = str(args.enabled).strip().lower() in {"1", "true", "yes", "on"}
    if not enabled:
        print(
            "WARNING: entity leak guard is DISABLED - "
            "anonymisation is UNENFORCED for this run.",
            file=sys.stderr,
        )
        return 0

    root = Path(args.scan_dir).resolve()
    if not root.is_dir():
        print(f"ERROR: scan dir does not exist: {root}", file=sys.stderr)
        return 2

    scanned, violations = scan(root)
    if violations:
        print(
            f"entity leak guard: FAILED - {len(violations)} violation(s) "
            f"across {scanned} scanned artifact(s)",
            file=sys.stderr,
        )
        for v in violations:
            print(f"  - {v}", file=sys.stderr)
        return 1

    print(
        f"entity leak guard: PASSED - scanned {scanned} artifact(s), "
        f"0 violations"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
