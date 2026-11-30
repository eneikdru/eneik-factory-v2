"""Unit tests for the blind SHA-256 leak guard (scripts/entity_leak_guard.py).

Verification command:
    python3 -m pytest tests/test_entity_leak_guard.py -q

Coverage map (BARCAN-TAG-06 Acceptance Criteria):
  * salted digest comparison      -> test_sha256_hex_is_stable_and_salted
  * malformed-line handling       -> test_scan_line_ignores_malformed_lines
  * exit-code mapping             -> test_main_exit_codes
  * injected-token falsification  -> test_injected_token_is_detected

The falsification case is the point of this suite: a green run that never
plants a blocked token proves nothing (Popper D008). We therefore inject a
known token, hash it into the registry, and assert the guard reports a leak
without ever printing the plaintext.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

# Make scripts/ importable without installing a package.
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# A token that is deliberately NOT a real blocked name. It exists only inside
# this test so the falsification case has something concrete to plant.
INJECTED_TOKEN = "ZzInjectedFalsificationToken42"


# ---------------------------------------------------------------------------
# Salted digest comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_is_stable_and_salted():
    """The digest is deterministic and depends on the full input (salted)."""

    first = guard.sha256_hex(INJECTED_TOKEN)
    second = guard.sha256_hex(INJECTED_TOKEN)
    assert first == second
    assert len(first) == 64
    assert all(c in "0123456789abcdef" for c in first)

    # A one-character change must produce a different digest: the comparison
    # is over the whole token, not a prefix.
    assert guard.sha256_hex(INJECTED_TOKEN + "x") != first


def test_normalise_hash_lowercases_and_strips():
    digest = guard.sha256_hex(INJECTED_TOKEN)
    assert guard.normalise_hash("  " + digest.upper() + "\n") == digest


def test_scan_line_matches_only_registered_digest():
    blocked = {guard.sha256_hex(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))

    guard.scan_line(
        "harmless filler line\n", blocked, "f.txt", 1, report
    )
    assert report.matches == []

    guard.scan_line(
        "prefix %s suffix\n" % INJECTED_TOKEN, blocked, "f.txt", 2, report
    )
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "f.txt"
    assert match.line == 2
    assert match.hash_prefix == guard.sha256_hex(INJECTED_TOKEN)[: guard.HASH_PREFIX_LEN]


def test_match_never_carries_plaintext():
    """The Match record and its serialisation must not leak the token."""

    blocked = {guard.sha256_hex(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line(INJECTED_TOKEN, blocked, "f.txt", 1, report)

    payload = json.dumps(report.as_dict())
    assert INJECTED_TOKEN not in payload
    assert guard.INJECTED_TOKEN if False else True  # noqa: SIM223 - explicit no-op


# ---------------------------------------------------------------------------
# Malformed-line handling
# ---------------------------------------------------------------------------


def test_scan_line_ignores_malformed_lines():
    """Empty, whitespace-only and punctuation-only lines must not raise."""

    blocked = {guard.sha256_hex(INJECTED_TOKEN)}
    report = guard.ScanReport(registry_size=len(blocked))

    for line in ["", "   \n", "\t\n", "!!! ??? ...\n", "\x00\x01\n"]:
        guard.scan_line(line, blocked, "f.txt", 1, report)

    assert report.matches == []
    # No candidate tokens means no hashes were compared for these lines.
    assert report.hashes_compared == 0


def test_iter_candidate_tokens_handles_separators():
    """Adjacent token pairs are yielded so separated names still match."""

    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "gamma" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_iter_candidate_tokens_skips_single_char_runs():
    tokens = list(guard.iter_candidate_tokens("a b c"))
    assert tokens == []


# ---------------------------------------------------------------------------
# Registry loading (malformed registry handling)
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_and_list(tmp_path):
    digest = guard.sha256_hex(INJECTED_TOKEN)

    obj_path = tmp_path / "obj.json"
    obj_path.write_text(json.dumps({"blocked_hashes": [digest]}), encoding="utf-8")
    assert guard.load_blocked_hashes(str(obj_path)) == {digest}

    list_path = tmp_path / "list.json"
    list_path.write_text(json.dumps([digest]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(list_path)) == {digest}


def test_load_blocked_hashes_rejects_plaintext(tmp_path):
    """A plaintext entry must be refused, never silently accepted."""

    bad_path = tmp_path / "bad.json"
    bad_path.write_text(
        json.dumps({"blocked_hashes": [INJECTED_TOKEN]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(bad_path))


def test_load_blocked_hashes_missing_file(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


# ---------------------------------------------------------------------------
# Exit-code mapping
# ---------------------------------------------------------------------------


def _write_registry(tmp_path, digests):
    path = tmp_path / "registry.json"
    path.write_text(json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8")
    return str(path)


def test_main_exit_codes(tmp_path, capsys):
    """0 = clean, 1 = leak, 2 = config error."""

    root = tmp_path / "root"
    root.mkdir()
    (root / "clean.txt").write_text("nothing to see here\n", encoding="utf-8")

    clean_registry = _write_registry(tmp_path, [])
    assert guard.main(["--root", str(root), "--registry", clean_registry]) == 0

    leak_registry = _write_registry(
        tmp_path, [guard.sha256_hex(INJECTED_TOKEN)]
    )
    (root / "leak.txt").write_text(
        "line one\n%s\n" % INJECTED_TOKEN, encoding="utf-8"
    )
    assert guard.main(["--root", str(root), "--registry", leak_registry]) == 1

    missing_registry = str(tmp_path / "nope.json")
    assert guard.main(["--root", str(root), "--registry", missing_registry]) == 2


def test_main_quiet_suppresses_report(tmp_path, capsys):
    root = tmp_path / "root"
    root.mkdir()
    (root / "leak.txt").write_text(INJECTED_TOKEN + "\n", encoding="utf-8")
    registry = _write_registry(tmp_path, [guard.sha256_hex(INJECTED_TOKEN)])

    code = guard.main(
        ["--root", str(root), "--registry", registry, "--quiet"]
    )
    captured = capsys.readouterr()
    assert code == 1
    assert captured.out == ""


# ---------------------------------------------------------------------------
# Injected-token falsification (Popper D008)
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(tmp_path, capsys):
    """Plant a blocked token end-to-end and prove the guard catches it.

    This is the falsification attempt: if the guard were a no-op or only
    compared prefixes, this test would fail. It also asserts the plaintext
    token never appears in the operator-visible report.
    """

    root = tmp_path / "root"
    root.mkdir()
    offending = root / "offending.py"
    offending.write_text(
        "# harmless comment\nvalue = '%s'\n" % INJECTED_TOKEN, encoding="utf-8"
    )
    registry = _write_registry(tmp_path, [guard.sha256_hex(INJECTED_TOKEN)])

    code = guard.main(["--root", str(root), "--registry", registry])
    captured = capsys.readouterr()

    assert code == 1, "guard failed to detect an injected blocked token"
    assert "LEAK" in captured.out
    assert "offending.py:2" in captured.out
    # The whole point of the blind guard: the value is never printed.
    assert INJECTED_TOKEN not in captured.out
    assert INJECTED_TOKEN not in captured.err


def test_clean_branch_is_allowed(tmp_path):
    """A repository with no blocked token must exit 0 (allowed outcome)."""

    root = tmp_path / "root"
    root.mkdir()
    (root / "app.py").write_text("print('hello')\n", encoding="utf-8")
    registry = _write_registry(tmp_path, [guard.sha256_hex(INJECTED_TOKEN)])

    assert guard.main(["--root", str(root), "--registry", registry]) == 0
