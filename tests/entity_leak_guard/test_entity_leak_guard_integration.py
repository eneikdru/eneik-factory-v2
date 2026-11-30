"""Integration tests for the registry + audit gate wiring.

Covers Acceptance Criterion 2: a fixture branch (a real directory tree) with a
seeded blocked token produces a blocked outcome, and a clean branch produces an
allowed one. The gate is exercised through the same public entry point the CI
job uses (``guard.main``), so the assertion is about the real exit code, not a
mock.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "scripts")))

import entity_leak_guard as guard  # noqa: E402


SEEDED_TOKEN = "zz-seeded-blocked-token-zz"
SEEDED_DIGEST = guard.sha256_hex(SEEDED_TOKEN)


def _make_branch(tmp_path, name, files):
    branch = tmp_path / name
    branch.mkdir()
    for relative, content in files.items():
        target = branch / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
    return branch


def _registry(tmp_path, digests):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": digests}), encoding="utf-8")
    return str(path)


def test_blocked_branch_is_rejected(tmp_path):
    registry = _registry(tmp_path, [SEEDED_DIGEST])
    branch = _make_branch(tmp_path, "blocked-branch", {
        "src/main/java/Example.java": "class Example {}\n",
        "docs/notes.md": "mentions %s in prose\n" % SEEDED_TOKEN,
    })
    code = guard.main(["--root", str(branch), "--registry", registry, "--quiet"])
    assert code == 1


def test_clean_branch_is_allowed(tmp_path):
    registry = _registry(tmp_path, [SEEDED_DIGEST])
    branch = _make_branch(tmp_path, "clean-branch", {
        "src/main/java/Example.java": "class Example {}\n",
        "docs/notes.md": "no blocked value here\n",
    })
    code = guard.main(["--root", str(branch), "--registry", registry, "--quiet"])
    assert code == 0


def test_blocked_branch_reports_offending_file_and_line(tmp_path, capsys):
    registry = _registry(tmp_path, [SEEDED_DIGEST])
    branch = _make_branch(tmp_path, "blocked-branch", {
        "a/first.txt": "clean line\n",
        "a/second.txt": "clean\n%s\n" % SEEDED_TOKEN,
    })
    guard.main(["--root", str(branch), "--registry", registry, "--json"])
    payload = json.loads(capsys.readouterr().out)
    assert payload["leaked"] is True
    assert len(payload["matches"]) == 1
    match = payload["matches"][0]
    assert match["path"].endswith("second.txt")
    assert match["line"] == 2


def test_blocked_branch_report_does_not_print_blocked_value(tmp_path, capsys):
    registry = _registry(tmp_path, [SEEDED_DIGEST])
    branch = _make_branch(tmp_path, "blocked-branch", {
        "leak.txt": SEEDED_TOKEN,
    })
    guard.main(["--root", str(branch), "--registry", registry])
    captured = capsys.readouterr()
    assert SEEDED_TOKEN not in captured.out
    assert SEEDED_TOKEN not in captured.err


def test_empty_registry_allows_everything(tmp_path):
    registry = _registry(tmp_path, [])
    branch = _make_branch(tmp_path, "any-branch", {
        "leak.txt": SEEDED_TOKEN,
    })
    code = guard.main(["--root", str(branch), "--registry", registry, "--quiet"])
    assert code == 0


def test_registry_with_multiple_digests_matches_the_seeded_one(tmp_path):
    other = guard.sha256_hex("zz-unrelated-token-zz")
    registry = _registry(tmp_path, [other, SEEDED_DIGEST])
    branch = _make_branch(tmp_path, "blocked-branch", {
        "leak.txt": SEEDED_TOKEN,
    })
    code = guard.main(["--root", str(branch), "--registry", registry, "--quiet"])
    assert code == 1


def test_shipped_registry_is_loadable_and_clean(tmp_path):
    """The committed registry must load and the committed tree must pass."""
    repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
    blocked = guard.load_blocked_hashes(guard.DEFAULT_REGISTRY)
    report = guard.scan(repo_root, blocked)
    assert report.leaked is False
