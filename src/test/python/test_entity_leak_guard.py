"""Falsification tests for scripts/entity_leak_guard.py (BARCAN-TAG-06).

These tests deliberately try to make the guard FAIL. A guard that only ever
passes on a clean tree proves nothing; the assertions below inject a blocked
token into a seeded fixture and require the guard to detect it, exit non-zero,
and report only a hash prefix plus a file path.

No plaintext blocked name is committed to the repository: every fixture is
generated at test time from a fixed seed string, and only its SHA-256 digest
is written into the temporary registry.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys

import pytest

REPO_ROOT = os.path.abspath(
    os.path.join(os.path.dirname(__file__), "..", "..", "..")
)
GUARD = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

# Fixed seed strings. The plaintext never leaves this module's memory: only
# the digest is written to disk, and the plaintext is never asserted against
# any committed artefact.
BLOCKED_SEED = "falsification-fixture-blocked-token-7f3a"
CLEAN_SEED = "falsification-fixture-clean-token-1c9e"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: str, digests) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


def _run_guard(root: str, registry: str, extra_args=None):
    args = [sys.executable, GUARD, "--root", root, "--registry", registry]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(
        args,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
        check=False,
    )


@pytest.fixture()
 def leaking_tree(tmp_path):
    """A tree that contains the blocked token in a scannable file."""
    root = tmp_path / "tree"
    root.mkdir()
    (root / "leak.py").write_text(
        "# injected fixture\nvalue = '%s'\n" % BLOCKED_SEED,
        encoding="utf-8",
    )
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_sha256(BLOCKED_SEED)])
    return str(root), str(registry)


@pytest.fixture()
 def clean_tree(tmp_path):
    """A tree that contains only non-blocked content."""
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.py").write_text(
        "# clean fixture\nvalue = '%s'\n" % CLEAN_SEED,
        encoding="utf-8",
    )
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [_sha256(BLOCKED_SEED)])
    return str(root), str(registry)


def test_injected_blocked_token_makes_guard_exit_non_zero(leaking_tree):
    root, registry = leaking_tree
    result = _run_guard(root, registry)
    assert result.returncode == 1, (
        "guard must fail when a blocked token is present; "
        "stdout=%r stderr=%r" % (result.stdout, result.stderr)
    )
    assert "LEAK DETECTED" in result.stdout


def test_leak_report_names_only_hash_prefix_and_path(leaking_tree):
    root, registry = leaking_tree
    result = _run_guard(root, registry, ["--json"])
    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"], "a leak must produce at least one match"
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert len(match["hash_prefix"]) == 12
        assert match["path"].endswith("leak.py")
    # The plaintext blocked name must never appear in the report.
    assert BLOCKED_SEED not in result.stdout
    assert BLOCKED_SEED not in result.stderr


def test_clean_tree_passes_with_zero_matches(clean_tree):
    root, registry = clean_tree
    result = _run_guard(root, registry, ["--json"])
    assert result.returncode == 0, (
        "clean tree must pass; stdout=%r stderr=%r"
        % (result.stdout, result.stderr)
    )
    payload = json.loads(result.stdout)
    assert payload["leaked"] is False
    assert payload["matches"] == []
    assert payload["registry_size"] == 1


def test_registry_rejects_plaintext_entry(tmp_path):
    """A plaintext name smuggled into the registry must be refused."""
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.py").write_text("value = 1\n", encoding="utf-8")
    registry = tmp_path / "blocked_hashes.json"
    _write_registry(str(registry), [BLOCKED_SEED])
    result = _run_guard(str(root), str(registry))
    assert result.returncode == 2, (
        "a non-digest registry entry must be a config error; "
        "stdout=%r stderr=%r" % (result.stdout, result.stderr)
    )
    assert BLOCKED_SEED not in result.stdout
    assert BLOCKED_SEED not in result.stderr


def test_missing_registry_is_a_config_error(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.py").write_text("value = 1\n", encoding="utf-8")
    missing = tmp_path / "does-not-exist.json"
    result = _run_guard(str(root), str(missing))
    assert result.returncode == 2


def test_quiet_mode_relies_on_exit_code_only(leaking_tree):
    root, registry = leaking_tree
    result = _run_guard(root, registry, ["--quiet"])
    assert result.returncode == 1
    assert result.stdout.strip() == ""
