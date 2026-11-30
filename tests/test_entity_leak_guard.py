"""Falsification tests for the blind SHA-256 entity leak guard.

Each test names the claim it tries to break. The blocked token used here is
synthetic and lives only inside the test process; the guard itself is never
handed a plaintext name.
"""

from __future__ import annotations

import hashlib
import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[1]
GUARD = REPO_ROOT / "scripts" / "entity_leak_guard.py"

SYNTHETIC_TOKEN = "synthetic_blocked_entity_5b2d3caf"


def _digest(token: str) -> str:
    return hashlib.sha256(token.strip().lower().encode("utf-8")).hexdigest()


def _write_blocked(tmp_path: Path, tokens: list[str]) -> Path:
    table = tmp_path / "blocked_hashes.json"
    table.write_text(
        json.dumps({"blocked_hashes": [_digest(t) for t in tokens]}),
        encoding="utf-8",
    )
    return table


def _run(table: Path, surface: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [
            sys.executable,
            str(GUARD),
            "--blocked-hashes",
            str(table),
            "--surface",
            str(surface),
        ],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_exits_non_zero(tmp_path: Path) -> None:
    """Claim: a file containing a blocked token makes the guard fail."""
    table = _write_blocked(tmp_path, [SYNTHETIC_TOKEN])
    surface = tmp_path / "surface"
    surface.mkdir()
    (surface / "leaky.txt").write_text(
        f"harmless line\nvalue = {SYNTHETIC_TOKEN}\n", encoding="utf-8"
    )

    result = _run(table, surface)

    assert result.returncode == 1, result.stdout + result.stderr
    assert "leaky.txt:2:" in result.stdout
    assert _digest(SYNTHETIC_TOKEN)[:12] in result.stdout


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    """Claim: a clean tree passes and the report states what was compared."""
    table = _write_blocked(tmp_path, [SYNTHETIC_TOKEN])
    surface = tmp_path / "surface"
    surface.mkdir()
    (surface / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

    result = _run(table, surface)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "files_scanned=1" in result.stdout
    assert "hashes_compared=1" in result.stdout
    assert "matches=0" in result.stdout


def test_guard_never_emits_plaintext_blocked_name(tmp_path: Path) -> None:
    """Claim: neither the guard source nor its output carries a plaintext name."""
    table = _write_blocked(tmp_path, [SYNTHETIC_TOKEN])
    surface = tmp_path / "surface"
    surface.mkdir()
    (surface / "leaky.txt").write_text(SYNTHETIC_TOKEN + "\n", encoding="utf-8")

    result = _run(table, surface)

    assert result.returncode == 1
    assert SYNTHETIC_TOKEN not in result.stdout
    assert SYNTHETIC_TOKEN not in result.stderr
    assert SYNTHETIC_TOKEN not in GUARD.read_text(encoding="utf-8")


def test_single_implementation_covers_all_surfaces(tmp_path: Path) -> None:
    """Claim: code, prompts, logs and context bundles share one scanner."""
    table = _write_blocked(tmp_path, [SYNTHETIC_TOKEN])
    for surface_name in ("code", "prompts", "logs", "context"):
        surface = tmp_path / surface_name
        surface.mkdir()
        (surface / "artefact.txt").write_text(
            f"{surface_name} {SYNTHETIC_TOKEN}\n", encoding="utf-8"
        )

    result = subprocess.run(
        [
            sys.executable,
            str(GUARD),
            "--blocked-hashes",
            str(table),
            "--surface",
            str(tmp_path / "code"),
            "--surface",
            str(tmp_path / "prompts"),
            "--surface",
            str(tmp_path / "logs"),
            "--surface",
            str(tmp_path / "context"),
        ],
        capture_output=True,
        text=True,
        check=False,
    )

    assert result.returncode == 1
    assert "files_scanned=4" in result.stdout
    assert "matches=4" in result.stdout


def test_malformed_hash_table_fails_closed(tmp_path: Path) -> None:
    """Claim: an untrusted hash table blocks instead of silently passing."""
    table = tmp_path / "blocked_hashes.json"
    table.write_text(json.dumps({"blocked_hashes": ["not-a-digest"]}), encoding="utf-8")
    surface = tmp_path / "surface"
    surface.mkdir()
    (surface / "clean.txt").write_text("clean\n", encoding="utf-8")

    result = _run(table, surface)

    assert result.returncode == 2
    assert "not-a-digest" not in result.stdout


@pytest.mark.parametrize("token", [SYNTHETIC_TOKEN, SYNTHETIC_TOKEN.upper()])
@pytest.mark.parametrize("surface_name", ["code", "prompts", "logs", "context"])
def test_every_surface_is_detected(
    tmp_path: Path, token: str, surface_name: str
) -> None:
    """Claim: normalisation does not create a blind spot per surface."""
    table = _write_blocked(tmp_path, [SYNTHETIC_TOKEN])
    surface = tmp_path / surface_name
    surface.mkdir()
    (surface / "artefact.txt").write_text(token + "\n", encoding="utf-8")

    result = _run(table, surface)

    assert result.returncode == 1, result.stdout + result.stderr
    assert token not in result.stdout
