"""Falsification-oriented tests for the blind SHA-256 leak guard.

Coverage map (BARCAN-TAG-06 acceptance criteria):
  * unit: salted digest comparison, malformed-line handling, exit-code mapping
  * unit: injected-token falsification (a token that IS in the registry must
    be found; a token that is NOT must not be reported)
  * end-to-end: the CLI aborts before commit on a leaking repository and
    reports file + line without printing the blocked value

All fixtures are deterministic: fixed tokens, tmp_path directories, no
randomness and no wall-clock dependence.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys

import pytest

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(REPO_ROOT, "scripts", "entity_leak_guard.py")

# Import the guard as a module so pure logic can be unit-tested directly.
sys.path.insert(0, os.path.join(REPO_ROOT, "scripts"))
import entity_leak_guard as guard  # noqa: E402


# A fixed, obviously synthetic token. It is not a real entity name; it exists
# only so the test can prove the guard finds exactly what the registry blocks.
SEEDED_TOKEN = "ZzqFalsifyToken0042"
CLEAN_TOKEN = "ZzqInnocentToken0043"


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------


def write_registry(path, tokens):
    """Write a blocked-hash registry containing the digests of ``tokens``."""

    payload = {"blocked_hashes": [guard.sha256_hex(t) for t in tokens]}
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(payload, handle)
    return path


def run_cli(args, cwd=None):
    """Run the guard CLI as a subprocess and return the completed process."""

    return subprocess.run(
        [sys.executable, SCRIPT] + list(args),
        cwd=cwd,
        capture_output=True,
        text=True,
    )


# ---------------------------------------------------------------------------
# Unit: hashing and salted digest comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_lowercase():
    assert guard.sha256_hex("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )
    assert guard.sha256_hex("abc") == guard.sha256_hex("abc")
    assert guard.sha256_hex("abc") != guard.sha256_hex("abd")


def test_normalise_hash_lowercases_and_strips():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


def test_scan_finds_seeded_token_and_ignores_clean_token(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])
    blocked = guard.load_blocked_hashes(str(registry))

    target = tmp_path / "sample.py"
    target.write_text(
        "clean = '%s'\nleak = '%s'\n" % (CLEAN_TOKEN, SEEDED_TOKEN),
        encoding="utf-8",
    )

    report = guard.scan(str(tmp_path), blocked, files=[str(target)])

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == str(target)
    assert match.line == 2
    assert match.hash_prefix == guard.sha256_hex(SEEDED_TOKEN)[: guard.HASH_PREFIX_LEN]


def test_scan_reports_clean_when_no_blocked_token_present(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])
    blocked = guard.load_blocked_hashes(str(registry))

    target = tmp_path / "sample.py"
    target.write_text("value = '%s'\n" % CLEAN_TOKEN, encoding="utf-8")

    report = guard.scan(str(tmp_path), blocked, files=[str(target)])

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned == 1


def test_scan_matches_multi_token_names(tmp_path):
    """A blocked name containing a separator is matched via adjacent pairs."""

    spaced = "Zzq Falsify Pair"
    registry = write_registry(tmp_path / "blocked.json", [spaced])
    blocked = guard.load_blocked_hashes(str(registry))

    target = tmp_path / "sample.md"
    target.write_text("prefix %s suffix\n" % spaced, encoding="utf-8")

    report = guard.scan(str(tmp_path), blocked, files=[str(target)])

    assert report.leaked is True
    assert report.matches[0].line == 1


def test_iter_candidate_tokens_yields_singles_and_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "gamma" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


# ---------------------------------------------------------------------------
# Unit: malformed-line / malformed-registry handling
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_rejects_plaintext_entries(tmp_path):
    registry = tmp_path / "blocked.json"
    registry.write_text(
        json.dumps({"blocked_hashes": ["not-a-digest"]}), encoding="utf-8"
    )

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    registry = tmp_path / "blocked.json"
    registry.write_text("{not json", encoding="utf-8")

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    registry = tmp_path / "blocked.json"
    registry.write_text(
        json.dumps([guard.sha256_hex(SEEDED_TOKEN)]), encoding="utf-8"
    )

    blocked = guard.load_blocked_hashes(str(registry))
    assert blocked == {guard.sha256_hex(SEEDED_TOKEN)}


def test_scan_tolerates_undecodable_bytes(tmp_path):
    """A file with invalid UTF-8 must not crash the scan."""

    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])
    blocked = guard.load_blocked_hashes(str(registry))

    target = tmp_path / "binaryish.txt"
    target.write_bytes(b"\xff\xfe garbage \x00 %s\n" % SEEDED_TOKEN.encode("utf-8"))

    report = guard.scan(str(tmp_path), blocked, files=[str(target)])

    assert report.leaked is True


def test_scan_skips_oversized_files(tmp_path, monkeypatch):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])
    blocked = guard.load_blocked_hashes(str(registry))

    target = tmp_path / "big.txt"
    target.write_text(SEEDED_TOKEN, encoding="utf-8")

    monkeypatch.setattr(guard, "MAX_FILE_BYTES", 1)
    report = guard.scan(str(tmp_path), blocked, files=[str(target)])

    assert report.leaked is False
    assert report.files_scanned == 0


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])
    target = tmp_path / "clean.py"
    target.write_text("value = '%s'\n" % CLEAN_TOKEN, encoding="utf-8")

    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(registry), "--quiet"]
    )
    assert code == 0


def test_main_returns_one_on_leak(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])
    target = tmp_path / "leak.py"
    target.write_text("value = '%s'\n" % SEEDED_TOKEN, encoding="utf-8")

    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(registry), "--quiet"]
    )
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    code = guard.main(
        [
            "--root",
            str(tmp_path),
            "--registry",
            str(tmp_path / "absent.json"),
            "--quiet",
        ]
    )
    assert code == 2


# ---------------------------------------------------------------------------
# End-to-end: operator journey through the real CLI
# ---------------------------------------------------------------------------


def test_cli_aborts_on_leak_and_never_prints_blocked_value(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])

    repo = tmp_path / "repo"
    repo.mkdir()
    offending = repo / "module.py"
    offending.write_text(
        "line one\nleaked = '%s'\nline three\n" % SEEDED_TOKEN,
        encoding="utf-8",
    )

    result = run_cli(
        ["--root", str(repo), "--registry", str(registry)], cwd=str(repo)
    )

    # The gate aborts: non-zero exit before any commit could happen.
    assert result.returncode == 1

    combined = result.stdout + result.stderr
    # The operator sees the offending file and line ...
    assert str(offending) in combined
    assert ":2" in combined
    # ... but never the blocked value itself.
    assert SEEDED_TOKEN not in combined
    assert "LEAK DETECTED" in combined


def test_cli_json_report_contains_no_plaintext(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])

    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "module.py").write_text(
        "leaked = '%s'\n" % SEEDED_TOKEN, encoding="utf-8"
    )

    result = run_cli(
        ["--root", str(repo), "--registry", str(registry), "--json"],
        cwd=str(repo),
    )

    assert result.returncode == 1
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert payload["matches"][0]["line"] == 1
    assert SEEDED_TOKEN not in result.stdout


def test_cli_allows_clean_repository(tmp_path):
    registry = write_registry(tmp_path / "blocked.json", [SEEDED_TOKEN])

    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "module.py").write_text(
        "value = '%s'\n" % CLEAN_TOKEN, encoding="utf-8"
    )

    result = run_cli(
        ["--root", str(repo), "--registry", str(registry)], cwd=str(repo)
    )

    assert result.returncode == 0
    assert "result: CLEAN" in result.stdout
