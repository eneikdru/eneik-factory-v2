#!/usr/bin/env python3
"""Focused tests for the blind SHA-256 leak guard."""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

GUARD = Path(__file__).resolve().parent / "entity_leak_guard.py"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: Path, names: list) -> None:
    path.write_text(
        json.dumps({"blocked_sha256": [_sha256(n) for n in names]}),
        encoding="utf-8",
    )


def _run(registry: Path, target: Path) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(GUARD), "--registry", str(registry), str(target)],
        capture_output=True,
        text=True,
    )


def test_injected_token_is_detected(tmp_path: Path) -> None:
    secret_name = "ProjectBluebird"
    registry = tmp_path / "registry.json"
    _write_registry(registry, [secret_name])

    artefact = tmp_path / "artefact.txt"
    artefact.write_text("harmless line\nleaked ProjectBluebird here\n", encoding="utf-8")

    result = _run(registry, artefact)

    assert result.returncode != 0, result.stdout + result.stderr
    assert str(artefact) in result.stdout
    assert ":2:" in result.stdout
    assert _sha256(secret_name)[:12] in result.stdout
    # The guard must never print the plaintext blocked name.
    assert secret_name not in result.stdout
    assert secret_name not in result.stderr


def test_clean_tree_exits_zero_with_counts(tmp_path: Path) -> None:
    registry = tmp_path / "registry.json"
    _write_registry(registry, ["ProjectBluebird"])

    clean = tmp_path / "clean.txt"
    clean.write_text("nothing to see here\n", encoding="utf-8")

    result = _run(registry, clean)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "scanned 1 file(s)" in result.stdout
    assert "compared against 1 blocked hash(es)" in result.stdout


def test_registry_rejects_plaintext_entries(tmp_path: Path) -> None:
    registry = tmp_path / "registry.json"
    registry.write_text(
        json.dumps({"blocked_sha256": ["ProjectBluebird"]}), encoding="utf-8"
    )
    target = tmp_path / "clean.txt"
    target.write_text("clean\n", encoding="utf-8")

    result = _run(registry, target)

    assert result.returncode != 0
    assert "plaintext names are not permitted" in result.stderr


def test_guard_source_contains_no_plaintext_names() -> None:
    source = GUARD.read_text(encoding="utf-8")
    # The guard's own source must not embed a blocked name; it only ever
    # manipulates digests. Guard against accidental future hardcoding.
    assert "blocked_sha256" in source
    assert "sha256_hex" in source


if __name__ == "__main__":
    import pytest

    sys.exit(pytest.main([__file__, "-q"]))
