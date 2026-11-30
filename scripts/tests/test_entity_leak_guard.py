"""Falsification tests for the blind SHA-256 leak guard.

Proves:
  * an injected blocked hash token is caught and the guard exits non-zero;
  * a clean tree exits zero and reports files/hashes compared;
  * the guard's own output contains only hashes and file references.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

GUARD = Path(__file__).resolve().parents[1] / "entity_leak_guard.py"


def _sha256(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def _write_manifest(path: Path, tokens: list[str]) -> None:
    path.write_text(
        json.dumps({"blocked_hashes": [_sha256(t) for t in tokens]}),
        encoding="utf-8",
    )


def _run(manifest: Path, root: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [
            sys.executable,
            str(GUARD),
            "--manifest",
            str(manifest),
            "--root",
            str(root),
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_fails(tmp_path: Path) -> None:
    blocked = "BlockedEntityName"
    manifest = tmp_path / "manifest.json"
    _write_manifest(manifest, [blocked])

    target = tmp_path / "leak.txt"
    target.write_text("prefix " + blocked + " suffix\n", encoding="utf-8")

    result = _run(manifest, tmp_path)
    assert result.returncode == 1, result.stdout + result.stderr
    assert "LEAK" in result.stdout
    assert str(target) in result.stdout
    assert ":1" in result.stdout
    assert _sha256(blocked)[:12] in result.stdout
    # The guard must never print the plaintext blocked name.
    assert blocked not in result.stdout
    assert blocked not in result.stderr


def test_clean_tree_passes_and_reports_counts(tmp_path: Path) -> None:
    manifest = tmp_path / "manifest.json"
    _write_manifest(manifest, ["SomeBlockedName"])

    clean = tmp_path / "clean.txt"
    clean.write_text("nothing to see here\n", encoding="utf-8")

    result = _run(manifest, tmp_path)
    assert result.returncode == 0, result.stdout + result.stderr
    assert "OK: 0 blocked hash matches" in result.stdout
    assert "file(s)" in result.stdout
    assert "hash(es) compared" in result.stdout


def test_guard_source_contains_no_plaintext_blocked_name() -> None:
    source = GUARD.read_text(encoding="utf-8")
    # The guard must not embed any blocked name; it only knows digests.
    assert "BlockedEntityName" not in source
    assert "SomeBlockedName" not in source
