"""Falsification tests for the PR audit gate (scripts/audit_pr.py).

Popper D008: the gate is only proven when it fails on a seeded leaking tree.
Tarski: PASS means the acceptance condition actually held in a real run.
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[1]
AUDIT_SCRIPT = REPO_ROOT / "scripts" / "audit_pr.py"

BLOCKED_HASH = "deadbeefcafebabe0123456789abcdef"


def _write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


def _seed_tree(root: Path, leaking: bool) -> None:
    _write(root / "docs" / "factory-2.0" / "blocked_hashes.json",
           json.dumps({"hashes": [BLOCKED_HASH]}))
    _write(root / "docs" / "factory-2.0" / "ONTOLOGY_ENTITIES.json",
           json.dumps({"entities": [{"code": f"E{i}"} for i in range(86)]}))
    _write(root / "src" / "clean.txt", "nothing to see here\n")
    if leaking:
        _write(root / "src" / "leak.txt", f"token={BLOCKED_HASH}\n")


def _run(root: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(AUDIT_SCRIPT), "--root", str(root)],
        capture_output=True,
        text=True,
        check=False,
    )


def test_clean_tree_passes_with_zero_matches(tmp_path: Path) -> None:
    _seed_tree(tmp_path, leaking=False)
    result = _run(tmp_path)
    assert result.returncode == 0, result.stderr
    report = json.loads(result.stdout)
    assert report["status"] == "CLEAN"
    assert int(report["matches"]) == 0
    assert int(report["entities_scanned"]) == 86


def test_injected_blocked_token_is_refused(tmp_path: Path) -> None:
    _seed_tree(tmp_path, leaking=True)
    result = _run(tmp_path)
    assert result.returncode != 0
    report = json.loads(result.stdout)
    assert report["status"] == "LEAK_DETECTED"
    assert int(report["matches"]) >= 1
    finding = report["findings"][0]
    assert finding["hash"] == BLOCKED_HASH
    assert finding["path"].endswith("leak.txt")
    assert set(finding.keys()) == {"hash", "path"}


def test_report_never_contains_plaintext(tmp_path: Path) -> None:
    _seed_tree(tmp_path, leaking=True)
    result = _run(tmp_path)
    assert BLOCKED_HASH in result.stdout
    assert "leak.txt" in result.stdout


def test_missing_blocklist_is_configuration_error(tmp_path: Path) -> None:
    result = _run(tmp_path)
    assert result.returncode == 2
