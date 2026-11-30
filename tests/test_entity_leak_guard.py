"""Falsification and regression suite for the blind SHA-256 leak guard.

Role: BARCAN-TAG-06 (QA Verification).

Design invariants proven here (Popper D008 - a gate must be shown to fail
when it must, not only to pass when nothing is wrong):

  * A blocked token injected into a fixture produces a non-zero exit code
    and a report that names only the hash prefix and the file path.
  * The guard never emits the plaintext blocked name in any output mode.
  * The registry loader refuses any entry that is not a 64-char hex digest,
    so a plaintext name can never be smuggled into the registry.
  * A clean tree yields exit code 0 and zero matches.

Every fixture is created inside pytest's ``tmp_path`` so no plaintext
blocked name is ever committed to the repository.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

# Make ``scripts/`` importable without installing a package.
_REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_SCRIPTS_DIR = os.path.join(_REPO_ROOT, "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A synthetic blocked name used only inside temporary fixtures. It is never
# written to the repository; it exists solely to prove the guard detects it.
_BLOCKED_NAME = "Zq7SyntheticBlockedToken"


def _write_registry(path: str, digests) -> str:
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)
    return path


# ---------------------------------------------------------------------------
# Unit: hash comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    digest = guard.sha256_hex(_BLOCKED_NAME)
    assert digest == guard.sha256_hex(_BLOCKED_NAME)
    assert digest == digest.lower()
    assert len(digest) == 64


def test_scan_line_records_match_without_plaintext():
    blocked = {guard.sha256_hex(_BLOCKED_NAME)}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line(
        "prefix %s suffix" % _BLOCKED_NAME,
        blocked,
        path="fixture.txt",
        line_number=7,
        report=report,
    )

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "fixture.txt"
    assert match.line == 7
    assert match.hash_prefix == guard.sha256_hex(_BLOCKED_NAME)[: guard.HASH_PREFIX_LEN]
    # The match object must not carry the plaintext name anywhere.
    assert _BLOCKED_NAME not in json.dumps(match.as_dict())


def test_scan_line_clean_when_token_absent():
    blocked = {guard.sha256_hex(_BLOCKED_NAME)}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line(
        "nothing interesting here",
        blocked,
        path="fixture.txt",
        line_number=1,
        report=report,
    )

    assert report.leaked is False
    assert report.matches == []


def test_adjacent_token_pair_is_hashed():
    """Names containing a separator must still be matched via token pairs."""
    blocked = {guard.sha256_hex("alpha beta")}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line(
        "alpha beta",
        blocked,
        path="fixture.txt",
        line_number=1,
        report=report,
    )

    assert report.leaked is True


# ---------------------------------------------------------------------------
# Unit: registry code validation
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_valid_digests(tmp_path):
    digest = guard.sha256_hex(_BLOCKED_NAME)
    registry = _write_registry(str(tmp_path / "blocked.json"), [digest])

    loaded = guard.load_blocked_hashes(registry)

    assert loaded == {digest}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    registry = _write_registry(str(tmp_path / "blocked.json"), [_BLOCKED_NAME])

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry)


def test_load_blocked_hashes_rejects_short_hex(tmp_path):
    registry = _write_registry(str(tmp_path / "blocked.json"), ["deadbeef"])

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry)


def test_load_blocked_hashes_missing_file_raises(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


# ---------------------------------------------------------------------------
# Integration: CLI against a seeded leaking tree
# ---------------------------------------------------------------------------


def test_cli_refuses_leaking_tree(tmp_path, capsys):
    """A seeded leak must produce a non-zero exit and a hash-only report."""
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "leak.txt").write_text(
        "harmless line\ncontains %s here\n" % _BLOCKED_NAME,
        encoding="utf-8",
    )
    registry = _write_registry(
        str(tmp_path / "blocked.json"),
        [guard.sha256_hex(_BLOCKED_NAME)],
    )

    exit_code = guard.main(
        ["--root", str(tree), "--registry", registry, "--json"]
    )
    captured = capsys.readouterr()

    assert exit_code == 1
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
    assert len(payload["matches"]) == 1
    match = payload["matches"][0]
    assert match["path"].endswith("leak.txt")
    assert match["hash_prefix"] == guard.sha256_hex(_BLOCKED_NAME)[: guard.HASH_PREFIX_LEN]
    # The report must never contain the plaintext blocked name.
    assert _BLOCKED_NAME not in captured.out


def test_cli_passes_clean_tree(tmp_path, capsys):
    tree = tmp_path / "tree"
    tree.mkdir()
    (tree / "clean.txt").write_text("nothing to see\n", encoding="utf-8")
    registry = _write_registry(
        str(tmp_path / "blocked.json"),
        [guard.sha256_hex(_BLOCKED_NAME)],
    )

    exit_code = guard.main(
        ["--root", str(tree), "--registry", registry, "--json"]
    )
    captured = capsys.readouterr()

    assert exit_code == 0
    payload = json.loads(captured.out)
    assert payload["leaked"] is False
    assert payload["matches"] == []


def test_cli_usage_error_on_bad_registry(tmp_path, capsys):
    registry = _write_registry(str(tmp_path / "blocked.json"), [_BLOCKED_NAME])

    exit_code = guard.main(["--root", str(tmp_path), "--registry", registry])
    captured = capsys.readouterr()

    assert exit_code == 2
    assert _BLOCKED_NAME not in captured.err


# ---------------------------------------------------------------------------
# End-to-end: clean repository copy passes the gate
# ---------------------------------------------------------------------------


def test_repository_scan_is_clean():
    """The committed repository must pass its own gate with zero matches."""
    registry = os.path.join(
        _REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    blocked = guard.load_blocked_hashes(registry)

    report = guard.scan(_REPO_ROOT, blocked)

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned > 0
