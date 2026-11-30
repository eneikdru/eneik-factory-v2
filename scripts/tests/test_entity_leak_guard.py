"""Unit tests for the blind SHA-256 entity leak guard.

Covers the pure logic only: digest computation, registry loading and its
plaintext-rejection guard, candidate token extraction, line/file scanning and
the exit-code mapping of ``main``. No filesystem fixture tree is built here;
that belongs to the integration test.

Every assertion is deterministic: no clock, no randomness, no network.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import entity_leak_guard as guard  # noqa: E402


# ---------------------------------------------------------------------------
# Hashing
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_known_vector():
    # SHA-256("abc") is a published, fixed vector: the digest function is
    # pinned to a value the test does not compute itself.
    assert guard.sha256_hex("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )


def test_sha256_hex_is_lowercase_hex_of_fixed_length():
    digest = guard.sha256_hex("ENT-001")
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_sha256_hex_is_deterministic():
    assert guard.sha256_hex("SLOT-00") == guard.sha256_hex("SLOT-00")


def test_normalise_hash_strips_and_lowercases():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Registry loading
# ---------------------------------------------------------------------------


def _write_registry(tmp_path, payload):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps(payload), encoding="utf-8")
    return str(path)


def test_load_blocked_hashes_accepts_object_form(tmp_path):
    digest = guard.sha256_hex("blocked-name")
    path = _write_registry(tmp_path, {"blocked_hashes": [digest]})
    assert guard.load_blocked_hashes(path) == {digest}


def test_load_blocked_hashes_accepts_bare_list_form(tmp_path):
    digest = guard.sha256_hex("blocked-name")
    path = _write_registry(tmp_path, [digest])
    assert guard.load_blocked_hashes(path) == {digest}


def test_load_blocked_hashes_normalises_case(tmp_path):
    digest = guard.sha256_hex("blocked-name")
    path = _write_registry(tmp_path, {"blocked_hashes": [digest.upper()]})
    assert guard.load_blocked_hashes(path) == {digest}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    # A registry that smuggles a plaintext name must be refused outright: the
    # guard would otherwise become the leak it exists to prevent.
    path = _write_registry(tmp_path, {"blocked_hashes": ["Some Real Name"]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_short_hex_entry(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": ["deadbeef"]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": [12345]})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    path = tmp_path / "broken.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_non_list_payload(tmp_path):
    path = _write_registry(tmp_path, {"blocked_hashes": "nope"})
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(path)


# ---------------------------------------------------------------------------
# Candidate extraction and line scanning
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_tokens():
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha" in tokens
    assert "beta" in tokens


def test_iter_candidate_tokens_yields_adjacent_pairs():
    # Names containing a separator must still be matchable without the guard
    # knowing the separator.
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha beta" in tokens


def test_iter_candidate_tokens_ignores_single_character_runs():
    assert list(guard.iter_candidate_tokens("a b c")) == []


def test_scan_line_records_match_without_plaintext():
    blocked = {guard.sha256_hex("leaked-token")}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("prefix leaked-token suffix", blocked, "f.txt", 7, report)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "f.txt"
    assert match.line == 7
    assert match.hash_prefix == guard.sha256_hex("leaked-token")[: guard.HASH_PREFIX_LEN]
    # The match object carries no plaintext field at all.
    assert "leaked-token" not in json.dumps(match.as_dict())


def test_scan_line_clean_line_records_nothing():
    blocked = {guard.sha256_hex("leaked-token")}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("nothing to see here", blocked, "f.txt", 1, report)
    assert report.leaked is False
    assert report.matches == []


def test_scan_line_counts_compared_hashes():
    blocked = set()
    report = guard.ScanReport()
    guard.scan_line("alpha beta", blocked, "f.txt", 1, report)
    # two single tokens plus one adjacent pair
    assert report.hashes_compared == 3


def test_scan_line_matches_multi_token_name():
    blocked = {guard.sha256_hex("alpha beta")}
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("x alpha beta y", blocked, "f.txt", 3, report)
    assert report.leaked is True
    assert report.matches[0].line == 3


# ---------------------------------------------------------------------------
# File discovery
# ---------------------------------------------------------------------------


def test_is_scannable_accepts_known_extension():
    assert guard.is_scannable("src/Main.java") is True


def test_is_scannable_accepts_known_basename():
    assert guard.is_scannable("Dockerfile") is True


def test_is_scannable_rejects_binary_extension():
    assert guard.is_scannable("logo.png") is False


def test_is_scannable_rejects_unknown_extension():
    assert guard.is_scannable("archive.bin") is False


def test_iter_scannable_files_skips_skipped_dirs(tmp_path):
    (tmp_path / "node_modules").mkdir()
    (tmp_path / "node_modules" / "dep.js").write_text("x", encoding="utf-8")
    (tmp_path / "keep.py").write_text("x", encoding="utf-8")

    found = [os.path.basename(p) for p in guard.iter_scannable_files(str(tmp_path))]
    assert found == ["keep.py"]


def test_iter_scannable_files_is_deterministic(tmp_path):
    for name in ("b.py", "a.py", "c.py"):
        (tmp_path / name).write_text("x", encoding="utf-8")
    first = list(guard.iter_scannable_files(str(tmp_path)))
    second = list(guard.iter_scannable_files(str(tmp_path)))
    assert first == second


# ---------------------------------------------------------------------------
# Report rendering
# ---------------------------------------------------------------------------


def test_format_report_clean_contains_no_match_lines():
    report = guard.ScanReport(files_scanned=2, hashes_compared=5, registry_size=1)
    rendered = guard.format_report(report)
    assert "result: CLEAN" in rendered
    assert "LEAK " not in rendered


def test_format_report_leak_names_file_and_line_only():
    blocked = {guard.sha256_hex("leaked-token")}
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("leaked-token", blocked, "src/App.java", 42, report)

    rendered = guard.format_report(report)
    assert "LEAK src/App.java:42" in rendered
    assert "result: LEAK DETECTED" in rendered
    # Falsification of the blind-guard invariant: the plaintext must not appear.
    assert "leaked-token" not in rendered


# ---------------------------------------------------------------------------
# Exit-code mapping (main)
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path):
    digest = guard.sha256_hex("leaked-token")
    registry = _write_registry(tmp_path, {"blocked_hashes": [digest]})
    root = tmp_path / "tree"
    root.mkdir()
    (root / "clean.py").write_text("print('hello')\n", encoding="utf-8")

    assert guard.main(["--root", str(root), "--registry", registry, "--quiet"]) == 0


def test_main_returns_one_on_leak(tmp_path):
    digest = guard.sha256_hex("leaked-token")
    registry = _write_registry(tmp_path, {"blocked_hashes": [digest]})
    root = tmp_path / "tree"
    root.mkdir()
    (root / "dirty.py").write_text("value = 'leaked-token'\n", encoding="utf-8")

    assert guard.main(["--root", str(root), "--registry", registry, "--quiet"]) == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    root = tmp_path / "tree"
    root.mkdir()
    missing = str(tmp_path / "absent.json")
    assert guard.main(["--root", str(root), "--registry", missing, "--quiet"]) == 2


def test_main_returns_two_on_plaintext_registry(tmp_path):
    registry = _write_registry(tmp_path, {"blocked_hashes": ["Some Real Name"]})
    root = tmp_path / "tree"
    root.mkdir()
    assert guard.main(["--root", str(root), "--registry", registry, "--quiet"]) == 2


def test_main_json_output_never_contains_plaintext(tmp_path, capsys):
    digest = guard.sha256_hex("leaked-token")
    registry = _write_registry(tmp_path, {"blocked_hashes": [digest]})
    root = tmp_path / "tree"
    root.mkdir()
    (root / "dirty.py").write_text("value = 'leaked-token'\n", encoding="utf-8")

    exit_code = guard.main(["--root", str(root), "--registry", registry, "--json"])
    captured = capsys.readouterr()

    assert exit_code == 1
    assert "leaked-token" not in captured.out
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["path"].endswith("dirty.py")
    assert payload["matches"][0]["line"] == 1


# ---------------------------------------------------------------------------
# Falsification: an injected token must be caught
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_by_scan(tmp_path):
    """Popper severe test: actively inject a blocked token and demand a hit.

    A green run on a clean tree proves nothing; this test constructs the
    counterexample the guard exists to catch.
    """
    injected = "injected-blocked-token"
    blocked = {guard.sha256_hex(injected)}

    target = tmp_path / "injected.java"
    target.write_text(
        "class Injected {\n    String v = \"%s\";\n}\n" % injected,
        encoding="utf-8",
    )

    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    assert report.matches[0].path.endswith("injected.java")
    assert report.matches[0].line == 2
    assert injected not in json.dumps(report.as_dict())
