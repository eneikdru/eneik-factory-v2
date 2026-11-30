"""Local verification runner for the blind entity leak guard.

Usage:
    python scripts/verify_no_leak.py --registry <registry.tsv> --salt <salt> [paths...]

Behaviour:
    * Scans the given paths (files or directories, recursively) for blocked
      entity tokens using entity_leak_guard.
    * On any finding, prints '<file>:<line>: blocked entity ENT-0NN (SLOT-NN)'
      for each finding and exits 1 BEFORE any commit step runs.
    * The blocked plaintext value is never printed.
    * Malformed registry input exits 2.
"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from entity_leak_guard import (  # noqa: E402
    EXIT_MALFORMED,
    MalformedRegistryError,
    exit_code_for,
    parse_registry,
    scan_text,
)

_SKIP_DIRS = {".git", "node_modules", "__pycache__", ".venv", "venv", "target", "build", "dist"}


def _iter_files(paths: list[str]) -> list[Path]:
    files: list[Path] = []
    for raw in paths:
        root = Path(raw)
        if root.is_file():
            files.append(root)
            continue
        for dirpath, dirnames, filenames in os.walk(root):
            dirnames[:] = [d for d in dirnames if d not in _SKIP_DIRS]
            for name in filenames:
                files.append(Path(dirpath) / name)
    return files


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Blind entity leak guard runner")
    parser.add_argument("--registry", required=True, help="path to registry TSV")
    parser.add_argument("--salt", required=True, help="salt used to build the registry")
    parser.add_argument("paths", nargs="*", default=["."], help="files or directories to scan")
    args = parser.parse_args(argv)

    try:
        registry_text = Path(args.registry).read_text(encoding="utf-8")
        entries = parse_registry(registry_text.splitlines())
    except (OSError, MalformedRegistryError) as exc:
        print(f"malformed registry: {exc}", file=sys.stderr)
        return EXIT_MALFORMED

    findings = []
    for file_path in _iter_files(args.paths):
        try:
            text = file_path.read_text(encoding="utf-8")
        except (OSError, UnicodeDecodeError):
            continue
        findings.extend(scan_text(str(file_path), text, entries, args.salt))

    if findings:
        for finding in findings:
            print(finding.render(), file=sys.stderr)
        print("ABORT: blocked entity leak detected; commit refused.", file=sys.stderr)
        return exit_code_for(findings)

    print("OK: no blocked entity leak detected.")
    return exit_code_for(findings)


if __name__ == "__main__":
    raise SystemExit(main())
