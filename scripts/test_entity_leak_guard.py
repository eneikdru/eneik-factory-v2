"""Falsification tests for the blind SHA-256 leak guard (BARCAN-TAG-07).

Each test maps to one acceptance criterion:

  * injected blocked token  -> exit 1, report carries path/line/hash prefix only
  * clean tree              -> exit 0, report states files and hashes compared
  * guard source and stdout -> hashes and file references only, no plaintext
  * one implementation      -> code, prompts, logs and context bundles all
                               covered by the same walk

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
from typing import List

import pytest

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
GUARD = os.path.join(SCRIPT_DIR, "entity_leak_guard.py")

# Import the guard as a module so unit-level assertions can reuse its helpers.
sys.path.insert(0, SCRIPT_DIR)
import entity_leak_guard as guard  # noqa: E402


# A synthetic blocked name. It is invented for the test and is not a real
# entity; the guard only ever sees its digest.
BLOCKED_NAME = "Zzq Test Blocked Entity Name"
BLOCKED_DIGEST = guard.sha256_hex(BLOCKED_NAME)


def write_registry(tmp_path, digests: List[str]) -> str:
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": digests}), encoding="utf-8"
    )
    return str(registry)


def run_guard(root: str, registry: str, *extra: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD, "--root", root, "--registry", registry, *extra],
        capture_output=True,
        text=True,
        check=False,
    )


def test_injected_blocked_token_exits_non_zero(tmp_path):
    """A file containing a blocked token must fail the gate."""

    registry = write_registry(tmp_path, [BLOCKED_DIGEST])
    target = tmp_path / "leaky.py"
    target.write_text(
        "clean_line = 1\nleak = '%s'\n" % BLOCKED_NAME, encoding="utf-8"
    )

    result = run_guard(str(tmp_path), registry)

    assert result.returncode == 1, result.stderr
    assert "LEAK" in result.stdout
    assert "leaky.py:2" in result.stdout
    assert BLOCKED_DIGEST[: guard.HASH_PREFIX_LEN] in result.stdout


def test_report_never_contains_plaintext(tmp_path):
    """Neither stdout nor stderr may echo the blocked name."""

    registry = write_registry(tmp_path, [BLOCKED_DIGEST])
    target = tmp_path / "leaky.md"
    target.write_text("context: %s\n" % BLOCKED_NAME, encoding="utf-8")

    result = run_guard(str(tmp_path), registry)

    assert result.returncode == 1
    assert BLOCKED_NAME not in result.stdout
    assert BLOCKED_NAME not in result.stderr


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    """A clean tree passes and the report states what was compared."""

    registry = write_registry(tmp_path, [BLOCKED_DIGEST])
    (tmp_path / "clean.py").write_text("value = 42\n", encoding="utf-8")

    result = run_guard(str(tmp_path), registry)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "result: CLEAN" in result.stdout
    assert "compared" in result.stdout
    assert "1 files" in result.stdout
    assert "1 blocked hashes" in result.stdout


def test_json_report_shape(tmp_path):
    """The JSON report exposes counts and hash prefixes, never plaintext."""

    registry = write_registry(tmp_path, [BLOCKED_DIGEST])
    (tmp_path / "leaky.log").write_text(BLOCKED_NAME + "\n", encoding="utf-8")

    result = run_guard(str(tmp_path), registry, "--json")

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["files_scanned"] == 1
    assert payload["registry_size"] == 1
    assert payload["matches"][0]["hash_prefix"] == BLOCKED_DIGEST[: guard.HASH_PREFIX_LEN]
    assert BLOCKED_NAME not in result.stdout


def test_all_surfaces_covered_by_one_walk(tmp_path):
    """Code, prompts, logs and context bundles are all scanned."""

    registry = write_registry(tmp_path, [BLOCKED_DIGEST])
    surfaces = {
        "code.py": BLOCKED_NAME,
        "prompt.prompt": BLOCKED_NAME,
        "run.log": BLOCKED_NAME,
        "bundle.jsonl": json.dumps({"text": BLOCKED_NAME}),
    }
    for name, body in surfaces.items():
        (tmp_path / name).write_text(body + "\n", encoding="utf-8")

    result = run_guard(str(tmp_path), registry, "--json")

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    hit_paths = {os.path.basename(m["path"]) for m in payload["matches"]}
    assert hit_paths == set(surfaces)


def test_registry_rejects_plaintext_entries(tmp_path):
    """A registry holding a plaintext name is refused, not silently used."""

    registry = write_registry(tmp_path, [BLOCKED_NAME])
    (tmp_path / "clean.py").write_text("value = 1\n", encoding="utf-8")

    result = run_guard(str(tmp_path), registry)

    assert result.returncode == 2
    assert "not a SHA-256 hex digest" in result.stderr
    assert BLOCKED_NAME not in result.stdout


def test_missing_registry_is_a_config_error(tmp_path):
    """A missing registry fails loudly instead of passing silently."""

    result = run_guard(str(tmp_path), str(tmp_path / "absent.json"))

    assert result.returncode == 2
    assert "registry not found" in result.stderr


def test_guard_source_contains_no_plaintext_blocked_name():
    """The guard's own source must not embed a blocked name."""

    with open(GUARD, "r", encoding="utf-8") as handle:
        source = handle.read()

    assert BLOCKED_NAME not in source
    assert BLOCKED_DIGEST not in source


@pytest.mark.parametrize(
    "line,expected",
    [
        ("alpha beta", ["alpha", "beta", "alpha beta"]),
        ("single", ["single"]),
        ("a b", ["a b"]),
    ],
)
def test_candidate_tokens_include_adjacent_pairs(line, expected):
    """Separated names are still hashable without the guard knowing them."""

    assert list(guard.iter_candidate_tokens(line)) == expected
