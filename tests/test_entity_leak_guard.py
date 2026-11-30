"""Falsification and regression suite for the blind entity leak guard.

Design invariants (BARCAN-TAG-06, Popper D008):
  * Every test that asserts a PASS also has a sibling that asserts the gate
    FAILS when it must. A guard that only ever returns 0 is not a guard.
  * No plaintext blocked name is ever written into the repository. Fixtures
    compute the SHA-256 digest at test time and inject only the digest into a
    temporary registry, and only the plaintext into a temporary scanned tree.
  * The report must name only the hash prefix and the file path, never the
    matched plaintext.
"""

from __future__ import annotations

import hashlib
import json
import os
import sys

import pytest

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "scripts"))

import entity_leak_guard as guard  # noqa: E402


# A synthetic token used only inside temporary fixtures. It is never committed
# as a blocked name; the registry receives its digest, the scanned tree receives
# the plaintext, and both live under pytest's tmp_path.
INJECTED_TOKEN = "Zq7SyntheticLeakToken"


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path, digests):
    path.write_text(json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8")
    return str(path)


def _write_tree(root, files):
    for relative, content in files.items():
        target = root / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
    return str(root)


# ---------------------------------------------------------------------------
# Unit: hash comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_reference_digest():
    assert guard.sha256_hex("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    registry = tmp_path / "blocked.json"
    registry.write_text(json.dumps({"blocked_hashes": ["not-a-digest"]}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_accepts_valid_digests(tmp_path):
    digest = _digest(INJECTED_TOKEN)
    registry = _write_registry(tmp_path / "blocked.json", [digest])
    assert guard.load_blocked_hashes(registry) == {digest}


def test_scan_reports_match_with_hash_prefix_and_path_only(tmp_path):
    digest = _digest(INJECTED_TOKEN)
    blocked = {digest}
    tree = _write_tree(
        tmp_path / "tree",
        {"src/leaky.py": "value = '%s'\n" % INJECTED_TOKEN},
    )

    report = guard.scan(tree, blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.hash_prefix == digest[: guard.HASH_PREFIX_LEN]
    assert match.path.endswith("leaky.py")
    # The report must never carry the plaintext that was matched.
    rendered = guard.format_report(report)
    assert INJECTED_TOKEN not in rendered
    assert digest[: guard.HASH_PREFIX_LEN] in rendered


def test_scan_clean_tree_reports_no_matches(tmp_path):
    blocked = {_digest(INJECTED_TOKEN)}
    tree = _write_tree(
        tmp_path / "tree",
        {"src/clean.py": "value = 'nothing to see here'\n"},
    )

    report = guard.scan(tree, blocked)

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned == 1


# ---------------------------------------------------------------------------
# Integration: CLI exit code is the gate
# ---------------------------------------------------------------------------


def test_cli_returns_non_zero_when_blocked_token_is_injected(tmp_path):
    digest = _digest(INJECTED_TOKEN)
    registry = _write_registry(tmp_path / "blocked.json", [digest])
    tree = _write_tree(
        tmp_path / "tree",
        {"src/leaky.py": "value = '%s'\n" % INJECTED_TOKEN},
    )

    exit_code = guard.main(["--root", tree, "--registry", registry, "--quiet"])

    assert exit_code == 1, "a leaking tree must be refused with a non-zero exit code"


def test_cli_returns_zero_on_clean_tree(tmp_path):
    digest = _digest(INJECTED_TOKEN)
    registry = _write_registry(tmp_path / "blocked.json", [digest])
    tree = _write_tree(
        tmp_path / "tree",
        {"src/clean.py": "value = 'nothing to see here'\n"},
    )

    exit_code = guard.main(["--root", tree, "--registry", registry, "--quiet"])

    assert exit_code == 0


def test_cli_returns_two_on_malformed_registry(tmp_path):
    registry = tmp_path / "blocked.json"
    registry.write_text(json.dumps({"blocked_hashes": ["plaintext"]}), encoding="utf-8")
    tree = _write_tree(tmp_path / "tree", {"src/clean.py": "x = 1\n"})

    exit_code = guard.main(["--root", tree, "--registry", str(registry), "--quiet"])

    assert exit_code == 2, "a malformed registry is a configuration error, not a pass"


def test_cli_json_report_contains_no_plaintext(tmp_path, capsys):
    digest = _digest(INJECTED_TOKEN)
    registry = _write_registry(tmp_path / "blocked.json", [digest])
    tree = _write_tree(
        tmp_path / "tree",
        {"src/leaky.py": "value = '%s'\n" % INJECTED_TOKEN},
    )

    exit_code = guard.main(["--root", tree, "--registry", registry, "--json"])
    captured = capsys.readouterr()

    assert exit_code == 1
    assert INJECTED_TOKEN not in captured.out
    payload = json.loads(captured.out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["hash_prefix"] == digest[: guard.HASH_PREFIX_LEN]


# ---------------------------------------------------------------------------
# Regression: the committed registry must stay digest-only
# ---------------------------------------------------------------------------


def test_committed_registry_is_digest_only():
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    registry_path = os.path.join(repo_root, "docs", "factory-2.0", "blocked_hashes.json")
    digests = guard.load_blocked_hashes(registry_path)
    for digest in digests:
        assert len(digest) == 64
        assert all(c in "0123456789abcdef" for c in digest)
