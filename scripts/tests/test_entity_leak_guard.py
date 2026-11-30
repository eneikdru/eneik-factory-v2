"""Falsification tests for the blind SHA-256 leak guard.

These tests prove the acceptance criteria:
  * an injected blocked token makes the guard exit non-zero and report only
    path, line and hash prefix;
  * a clean tree exits zero and reports files and hashes compared;
  * the guard's source, stdout and log output never contain a plaintext name.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: Path, names: list[str]) -> Path:
    path.write_text(
        json.dumps({"version": 1, "algorithm": "sha256", "hashes": [_sha256(n) for n in names]}),
        encoding="utf-8",
    )
    return path


def _run_guard(roots: list[Path], registry: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(GUARD_PATH), "--registry", str(registry), *[str(r) for r in roots]],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_exits_non_zero_and_reports_hash_only(tmp_path: Path) -> None:
    blocked_name = "ZephyrionQuasar"
    registry = _write_registry(tmp_path / "blocked_hashes.json", [blocked_name])

    artefact = tmp_path / "artefact.py"
    artefact.write_text(
        "clean_line = 1\nleaked = 'ZephyrionQuasar'\n",
        encoding="utf-8",
    )

    result = _run_guard([artefact], registry)

    assert result.returncode == 1, result.stderr
    expected_prefix = _sha256(blocked_name)[: guard.DEFAULT_HASH_PREFIX_LEN]
    assert expected_prefix in result.stdout
    assert f"{artefact}:2:" in result.stdout
    assert blocked_name not in result.stdout
    assert blocked_name not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path: Path) -> None:
    registry = _write_registry(tmp_path / "blocked_hashes.json", ["ZephyrionQuasar"])

    clean = tmp_path / "clean.py"
    clean.write_text("value = 42\n", encoding="utf-8")

    result = _run_guard([clean], registry)

    assert result.returncode == 0, result.stderr
    assert "1 file(s) compared against 1 blocked hash(es)" in result.stdout


def test_guard_source_contains_no_plaintext_blocked_name() -> None:
    source = GUARD_PATH.read_text(encoding="utf-8")
    assert "ZephyrionQuasar" not in source


def test_registry_rejects_plaintext_entries(tmp_path: Path) -> None:
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(json.dumps({"hashes": ["ZephyrionQuasar"]}), encoding="utf-8")

    result = _run_guard([tmp_path], registry)

    assert result.returncode == 2
    assert "ZephyrionQuasar" not in result.stdout
    assert "ZephyrionQuasar" not in result.stderr


def test_single_implementation_covers_all_surfaces(tmp_path: Path) -> None:
    blocked_name = "ZephyrionQuasar"
    registry = _write_registry(tmp_path / "blocked_hashes.json", [blocked_name])

    surfaces = {
        "code.py": f"x = '{blocked_name}'\n",
        "prompt.prompt": f"system: {blocked_name}\n",
        "run.log": f"INFO {blocked_name}\n",
        "context.json": json.dumps({"entity": blocked_name}),
    }
    for name, content in surfaces.items():
        (tmp_path / name).write_text(content, encoding="utf-8")

    result = _run_guard([tmp_path], registry)

    assert result.returncode == 1, result.stderr
    for name in surfaces:
        assert name in result.stdout
    assert blocked_name not in result.stdout
    assert blocked_name not in result.stderr


@pytest.mark.parametrize("bad_entry", ["not-a-hash", "a" * 63, "g" * 64])
def test_registry_rejects_malformed_digests(tmp_path: Path, bad_entry: str) -> None:
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(json.dumps({"hashes": [bad_entry]}), encoding="utf-8")

    result = _run_guard([tmp_path], registry)

    assert result.returncode == 2
