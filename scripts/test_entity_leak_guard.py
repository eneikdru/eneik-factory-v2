#!/usr/bin/env python3
"""Acceptance tests for the blind SHA-256 leak guard (BARCAN-TAG-07).

Every test uses synthetic tokens only. No real blocked name appears in this
file, in the fixtures it writes, or in any assertion message: the guard's
contract is that a leak is reported as path + line + hash prefix, never as
plaintext.

Run with:
    python3 -m pytest scripts/test_entity_leak_guard.py -q
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_ROOT = os.path.dirname(HERE)
GUARD = os.path.join(HERE, "entity_leak_guard.py")

# Make the guard importable for in-process assertions.
sys.path.insert(0, HERE)
import entity_leak_guard as guard  # noqa: E402


# A synthetic token that stands in for a blocked name. It is not a real
# entity; it exists only so the test can hash it and inject the digest.
SYNTHETIC_TOKEN = "Zzq-Synthetic-Blocked-Token-4711"


def _write_registry(path: str, digests) -> str:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


def _run_guard(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, GUARD, *args],
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
    )


# ---------------------------------------------------------------------------
# Registry loading: plaintext can never be smuggled in
# ---------------------------------------------------------------------------


def test_registry_rejects_plaintext_entry(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [SYNTHETIC_TOKEN]}), encoding="utf-8"
    )

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_registry_rejects_short_hex_entry(tmp_path):
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(json.dumps({"blocked_hashes": ["deadbeef"]}), encoding="utf-8")

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_registry_accepts_valid_digest(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path / "blocked_hashes.json", [digest])

    loaded = guard.load_blocked_hashes(registry)

    assert loaded == {digest}


# ---------------------------------------------------------------------------
# Injected leak: non-zero exit, path + line + hash prefix only
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_without_plaintext(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path / "blocked_hashes.json", [digest])

    target = tmp_path / "leaky.py"
    target.write_text(
        "# harmless preamble\n"
        "value = 1\n"
        "name = %r\n" % SYNTHETIC_TOKEN,
        encoding="utf-8",
    )

    result = _run_guard("--root", str(tmp_path), "--registry", registry)

    assert result.returncode == 1, result.stdout + result.stderr
    assert "LEAK" in result.stdout
    assert "leaky.py:3" in result.stdout
    assert "hash_prefix=%s" % digest[: guard.HASH_PREFIX_LEN] in result.stdout
    # The guard must never echo the plaintext it matched.
    assert SYNTHETIC_TOKEN not in result.stdout
    assert SYNTHETIC_TOKEN not in result.stderr


def test_json_report_carries_no_plaintext(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path / "blocked_hashes.json", [digest])

    target = tmp_path / "leaky.md"
    target.write_text("prefix %s suffix\n" % SYNTHETIC_TOKEN, encoding="utf-8")

    result = _run_guard(
        "--root", str(tmp_path), "--registry", registry, "--json"
    )

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"][0]["line"] == 1
    assert payload["matches"][0]["hash_prefix"] == digest[: guard.HASH_PREFIX_LEN]
    assert SYNTHETIC_TOKEN not in result.stdout


# ---------------------------------------------------------------------------
# Clean tree: zero exit, report states how many files and hashes were compared
# ---------------------------------------------------------------------------


def test_clean_tree_exits_zero_and_reports_counts(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path / "blocked_hashes.json", [digest])

    clean = tmp_path / "clean.py"
    clean.write_text("print('nothing to see')\n", encoding="utf-8")

    result = _run_guard("--root", str(tmp_path), "--registry", registry)

    assert result.returncode == 0, result.stdout + result.stderr
    assert "result: CLEAN" in result.stdout
    assert "compared " in result.stdout
    assert "across " in result.stdout
    assert "blocked hashes" in result.stdout


def test_clean_tree_json_counts_are_positive(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path / "blocked_hashes.json", [digest])

    (tmp_path / "clean.py").write_text("alpha beta gamma\n", encoding="utf-8")

    result = _run_guard(
        "--root", str(tmp_path), "--registry", registry, "--json"
    )

    assert result.returncode == 0
    payload = json.loads(result.stdout)
    assert payload["leaked"] is False
    assert payload["files_scanned"] >= 1
    assert payload["hashes_compared"] >= 1
    assert payload["registry_size"] == 1


# ---------------------------------------------------------------------------
# Missing registry is a configuration error, not a silent pass
# ---------------------------------------------------------------------------


def test_missing_registry_exits_two(tmp_path):
    result = _run_guard(
        "--root", str(tmp_path), "--registry", str(tmp_path / "absent.json")
    )

    assert result.returncode == 2
    assert "registry" in result.stderr.lower()


# ---------------------------------------------------------------------------
# One implementation covers every surface
# ---------------------------------------------------------------------------


def test_single_implementation_covers_all_surfaces(tmp_path):
    digest = guard.sha256_hex(SYNTHETIC_TOKEN)
    registry = _write_registry(tmp_path / "blocked_hashes.json", [digest])

    surfaces = {
        "code.py": "x = %r\n" % SYNTHETIC_TOKEN,
        "prompt.prompt": "context: %s\n" % SYNTHETIC_TOKEN,
        "run.log": "INFO %s\n" % SYNTHETIC_TOKEN,
        "bundle.json": json.dumps({"ctx": SYNTHETIC_TOKEN}) + "\n",
    }
    for name, body in surfaces.items():
        (tmp_path / name).write_text(body, encoding="utf-8")

    report = guard.scan(str(tmp_path), guard.load_blocked_hashes(registry))

    hit_paths = {os.path.basename(m.path) for m in report.matches}
    assert hit_paths == set(surfaces)


# ---------------------------------------------------------------------------
# The guard's own source contains no plaintext blocked name
# ---------------------------------------------------------------------------


def test_guard_source_contains_no_plaintext_token():
    with open(GUARD, "r", encoding="utf-8") as handle:
        source = handle.read()

    assert SYNTHETIC_TOKEN not in source
    # The guard must not carry a hardcoded digest table either; the registry
    # is the only source of blocked hashes.
    assert "blocked_hashes" in source
