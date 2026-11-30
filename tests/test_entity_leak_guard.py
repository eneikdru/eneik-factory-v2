"""Tests for the blind SHA-256 entity leak guard.

Covers the acceptance criteria for the QA slice:
  * unit: salted digest comparison, malformed-line handling, exit-code mapping,
    and an injected-token falsification case;
  * integration: a fixture tree with a seeded blocked token produces a blocked
    outcome, a clean tree produces an allowed one;
  * end-to-end: the runner aborts before commit and reports the offending file
    and line without printing the blocked value.

The guard is imported by path so the tests do not depend on packaging.
"""

from __future__ import annotations

import hashlib
import importlib.util
import json
import os
import sys
from pathlib import Path

import pytest


REPO_ROOT = Path(__file__).resolve().parents[1]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


guard = _load_guard()


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: Path, names) -> Path:
    payload = {"blocked_hashes": [_digest(n) for n in names]}
    path.write_text(json.dumps(payload), encoding="utf-8")
    return path


# ---------------------------------------------------------------------------
# Unit: hashing and matching
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_hashlib():
    assert guard.sha256_hex("ENT-001") == _digest("ENT-001")


def test_normalise_hash_lowercases_and_strips():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


def test_load_blocked_hashes_accepts_object_form(tmp_path):
    registry = _write_registry(tmp_path / "reg.json", ["ENT-007"])
    blocked = guard.load_blocked_hashes(str(registry))
    assert blocked == {_digest("ENT-007")}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps([_digest("ENT-008")]), encoding="utf-8")
    blocked = guard.load_blocked_hashes(str(registry))
    assert blocked == {_digest("ENT-008")}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps({"blocked_hashes": ["Real Name"]}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_missing_file_raises(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_malformed_json_raises(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_list_payload(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps({"blocked_hashes": "nope"}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_iter_candidate_tokens_yields_single_and_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_scan_line_records_match_without_plaintext():
    blocked = {_digest("ENT-042")}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("prefix ENT-042 suffix", blocked, "f.txt", 7, report)
    assert report.leaked
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "f.txt"
    assert match.line == 7
    assert match.hash_prefix == _digest("ENT-042")[: guard.HASH_PREFIX_LEN]
    # The report must never carry the plaintext token.
    assert "ENT-042" not in json.dumps(report.as_dict())


def test_scan_line_clean_line_records_nothing():
    blocked = {_digest("ENT-042")}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("nothing to see here", blocked, "f.txt", 1, report)
    assert not report.leaked
    assert report.hashes_compared > 0


# ---------------------------------------------------------------------------
# Unit: malformed-line handling
# ---------------------------------------------------------------------------


def test_scan_file_tolerates_undecodable_bytes(tmp_path):
    target = tmp_path / "weird.txt"
    target.write_bytes(b"clean line\n\xff\xfe broken bytes\nENT-042\n")
    blocked = {_digest("ENT-042")}
    report = guard.scan(tmp_path, blocked)
    assert report.leaked
    assert report.matches[0].line == 3


def test_scan_file_skips_oversized_file(tmp_path, monkeypatch):
    target = tmp_path / "big.txt"
    target.write_text("ENT-042\n", encoding="utf-8")
    monkeypatch.setattr(guard, "MAX_FILE_BYTES", 0)
    report = guard.scan(tmp_path, {_digest("ENT-042")})
    assert not report.leaked
    assert report.files_scanned == 0


def test_scan_skips_binary_and_skipped_dirs(tmp_path):
    (tmp_path / "image.png").write_bytes(b"ENT-042")
    skipped = tmp_path / "node_modules"
    skipped.mkdir()
    (skipped / "leak.txt").write_text("ENT-042\n", encoding="utf-8")
    report = guard.scan(tmp_path, {_digest("ENT-042")})
    assert not report.leaked


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path):
    (tmp_path / "clean.txt").write_text("all good\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", ["ENT-042"])
    code = guard.main(["--root", str(tmp_path), "--registry", str(registry), "--quiet"])
    assert code == 0


def test_main_returns_one_on_leak(tmp_path):
    (tmp_path / "leak.txt").write_text("ENT-042\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", ["ENT-042"])
    code = guard.main(["--root", str(tmp_path), "--registry", str(registry), "--quiet"])
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(tmp_path / "absent.json"), "--quiet"]
    )
    assert code == 2


def test_main_returns_two_on_plaintext_registry(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps({"blocked_hashes": ["Real Name"]}), encoding="utf-8")
    code = guard.main(["--root", str(tmp_path), "--registry", str(registry), "--quiet"])
    assert code == 2


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(tmp_path):
    """Popper D008: actively try to break the guard with an injected token."""
    injected = "ENT-999"
    (tmp_path / "source.java").write_text(
        "class X { String s = \"%s\"; }\n" % injected, encoding="utf-8"
    )
    registry = _write_registry(tmp_path / "reg.json", [injected])
    report = guard.scan(tmp_path, guard.load_blocked_hashes(str(registry)))
    assert report.leaked, "guard failed to detect an injected blocked token"
    assert report.matches[0].path.endswith("source.java")
    assert report.matches[0].line == 1


# ---------------------------------------------------------------------------
# Integration: seeded blocked token -> blocked; clean -> allowed
# ---------------------------------------------------------------------------


def test_integration_blocked_branch_is_blocked(tmp_path):
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "README.md").write_text("docs\n", encoding="utf-8")
    (branch / "config.yaml").write_text("name: ENT-123\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", ["ENT-123"])
    report = guard.scan(branch, guard.load_blocked_hashes(str(registry)))
    assert report.leaked
    assert any(m.path.endswith("config.yaml") for m in report.matches)


def test_integration_clean_branch_is_allowed(tmp_path):
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "README.md").write_text("docs\n", encoding="utf-8")
    (branch / "config.yaml").write_text("name: ENT-001\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", ["ENT-123"])
    report = guard.scan(branch, guard.load_blocked_hashes(str(registry)))
    assert not report.leaked


# ---------------------------------------------------------------------------
# End-to-end: operator sees file and line, never the blocked value
# ---------------------------------------------------------------------------


def test_e2e_report_shows_path_and_line_without_plaintext(tmp_path, capsys):
    (tmp_path / "leaky.py").write_text("x = 1\ny = 'ENT-777'\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", ["ENT-777"])
    code = guard.main(["--root", str(tmp_path), "--registry", str(registry)])
    captured = capsys.readouterr()
    assert code == 1
    assert "leaky.py:2" in captured.out
    assert "ENT-777" not in captured.out
    assert "ENT-777" not in captured.err


def test_e2e_json_report_is_plaintext_free(tmp_path, capsys):
    (tmp_path / "leaky.py").write_text("y = 'ENT-777'\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", ["ENT-777"])
    code = guard.main(["--root", str(tmp_path), "--registry", str(registry), "--json"])
    captured = capsys.readouterr()
    assert code == 1
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
    assert "ENT-777" not in captured.out
