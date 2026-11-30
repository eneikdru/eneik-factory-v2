"""Falsification tests for the blind SHA-256 entity leak guard.

Role: BARCAN-TAG-06 (QA Verification).

These tests are written to *break* the guard, not to confirm it:

  * salted/digest comparison must match a blocked name without the guard
    ever holding or printing the plaintext (Tarski T-scheme: PASS is true
    only when the leak is really detected in a real run);
  * malformed registry lines must be rejected loudly (exit 2), never
    silently ignored;
  * exit-code mapping must be 0 = clean, 1 = leak, 2 = config error;
  * the injected-token falsification case: a token planted in a scanned
    file must be caught, and the report must name file + line while never
    echoing the blocked value.

All hashing is deterministic (SHA-256 over UTF-8), so no seed is needed.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

sys.path.insert(0, os.path.join(REPO_ROOT, "scripts"))

import entity_leak_guard as guard  # noqa: E402


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def write_registry(path, digests):
    with open(path, "w", encoding="utf-8") as handle:
        json.dump({"blocked_hashes": list(digests)}, handle)


def run_guard(root, registry, extra_args=None):
    args = [
        sys.executable,
        SCRIPT,
        "--root",
        str(root),
        "--registry",
        str(registry),
    ]
    if extra_args:
        args.extend(extra_args)
    return subprocess.run(
        args,
        capture_output=True,
        text=True,
        cwd=REPO_ROOT,
    )


# ---------------------------------------------------------------------------
# Unit: pure hashing / matching logic
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    digest = guard.sha256_hex("ENT-001")
    assert digest == guard.sha256_hex("ENT-001")
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_sha256_hex_distinguishes_values():
    assert guard.sha256_hex("ENT-001") != guard.sha256_hex("ENT-002")


def test_normalise_hash_lowercases_and_strips():
    raw = "  " + guard.sha256_hex("ENT-001").upper() + "\n"
    assert guard.normalise_hash(raw) == guard.sha256_hex("ENT-001")


def test_scan_line_matches_blocked_digest_without_plaintext():
    blocked_name = "ENT-042"
    blocked = {guard.sha256_hex(blocked_name)}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line(
        "prefix %s suffix" % blocked_name,
        blocked,
        "fixture.txt",
        7,
        report,
    )

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "fixture.txt"
    assert match.line == 7
    assert match.hash_prefix == guard.sha256_hex(blocked_name)[: guard.HASH_PREFIX_LEN]
    # The match object must not carry the plaintext anywhere.
    assert blocked_name not in json.dumps(match.as_dict())


def test_scan_line_clean_line_records_no_match():
    blocked = {guard.sha256_hex("ENT-042")}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line("nothing to see here", blocked, "fixture.txt", 1, report)

    assert report.leaked is False
    assert report.matches == []
    assert report.hashes_compared > 0


def test_iter_candidate_tokens_includes_adjacent_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "gamma" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_is_scannable_accepts_source_and_rejects_binary():
    assert guard.is_scannable("a/b/Thing.java") is True
    assert guard.is_scannable("a/b/notes.md") is True
    assert guard.is_scannable("a/b/image.png") is False
    assert guard.is_scannable("a/b/archive.zip") is False


# ---------------------------------------------------------------------------
# Unit: registry loading and malformed-line handling
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_form(tmp_path):
    registry = tmp_path / "blocked.json"
    digest = guard.sha256_hex("ENT-001")
    write_registry(registry, [digest])

    loaded = guard.load_blocked_hashes(str(registry))

    assert loaded == {digest}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    registry = tmp_path / "blocked.json"
    digest = guard.sha256_hex("ENT-001")
    registry.write_text(json.dumps([digest]), encoding="utf-8")

    loaded = guard.load_blocked_hashes(str(registry))

    assert loaded == {digest}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    registry = tmp_path / "blocked.json"
    write_registry(registry, ["ENT-001"])

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_hex_digest(tmp_path):
    registry = tmp_path / "blocked.json"
    write_registry(registry, ["z" * 64])

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_malformed_json(tmp_path):
    registry = tmp_path / "blocked.json"
    registry.write_text("{not json", encoding="utf-8")

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path):
    registry = tmp_path / "blocked.json"
    write_registry(registry, [12345])

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


# ---------------------------------------------------------------------------
# Integration: exit-code mapping through the real CLI
# ---------------------------------------------------------------------------


def test_cli_exit_zero_on_clean_tree(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.txt").write_text("nothing blocked here\n", encoding="utf-8")
    registry = tmp_path / "blocked.json"
    write_registry(registry, [guard.sha256_hex("ENT-042")])

    result = run_guard(root, registry)

    assert result.returncode == 0, result.stderr
    assert "result: CLEAN" in result.stdout


def test_cli_exit_one_on_leak(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "leaky.txt").write_text("line one\nENT-042 appears here\n", encoding="utf-8")
    registry = tmp_path / "blocked.json"
    write_registry(registry, [guard.sha256_hex("ENT-042")])

    result = run_guard(root, registry)

    assert result.returncode == 1, result.stderr
    assert "LEAK DETECTED" in result.stdout


def test_cli_exit_two_on_malformed_registry(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.txt").write_text("clean\n", encoding="utf-8")
    registry = tmp_path / "blocked.json"
    write_registry(registry, ["not-a-digest"])

    result = run_guard(root, registry)

    assert result.returncode == 2
    assert "entity_leak_guard:" in result.stderr


def test_cli_exit_two_on_missing_registry(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.txt").write_text("clean\n", encoding="utf-8")

    result = run_guard(root, tmp_path / "absent.json")

    assert result.returncode == 2


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught, reported by path+line,
# and never echoed in plaintext.
# ---------------------------------------------------------------------------


def test_injected_token_is_caught_and_not_printed(tmp_path):
    blocked_name = "ENT-777"
    root = tmp_path / "tree"
    root.mkdir()
    offending = root / "offending.java"
    offending.write_text(
        "class A {\n    // injected %s\n}\n" % blocked_name,
        encoding="utf-8",
    )
    registry = tmp_path / "blocked.json"
    write_registry(registry, [guard.sha256_hex(blocked_name)])

    result = run_guard(root, registry)

    assert result.returncode == 1, result.stderr
    combined = result.stdout + result.stderr
    # The offending file and line must be visible to the operator.
    assert "offending.java" in combined
    assert ":2" in combined
    # The blocked value itself must never be printed.
    assert blocked_name not in combined


def test_json_report_contains_no_plaintext(tmp_path):
    blocked_name = "ENT-888"
    root = tmp_path / "tree"
    root.mkdir()
    (root / "leak.md").write_text("value %s\n" % blocked_name, encoding="utf-8")
    registry = tmp_path / "blocked.json"
    write_registry(registry, [guard.sha256_hex(blocked_name)])

    result = run_guard(root, registry, extra_args=["--json"])

    assert result.returncode == 1, result.stderr
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"][0]["path"].endswith("leak.md")
    assert blocked_name not in result.stdout


def test_quiet_mode_relies_on_exit_code_only(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    (root / "leak.txt").write_text("ENT-999\n", encoding="utf-8")
    registry = tmp_path / "blocked.json"
    write_registry(registry, [guard.sha256_hex("ENT-999")])

    result = run_guard(root, registry, extra_args=["--quiet"])

    assert result.returncode == 1
    assert result.stdout.strip() == ""


def test_skipped_directories_are_not_scanned(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    skipped = root / ".eneik"
    skipped.mkdir()
    (skipped / "leak.txt").write_text("ENT-042\n", encoding="utf-8")
    registry = tmp_path / "blocked.json"
    write_registry(registry, [guard.sha256_hex("ENT-042")])

    result = run_guard(root, registry)

    assert result.returncode == 0, result.stdout
