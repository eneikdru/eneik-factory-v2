"""Integration tests: registry + audit integration over a real fixture tree.

Covers Acceptance Criterion 2: a fixture branch with a seeded blocked token
produces a blocked outcome, and a clean branch produces an allowed one. The
tests exercise the real ``scan`` walk over real files on disk.
"""

from __future__ import annotations

import os

import entity_leak_guard as guard
from conftest import BLOCKED_TOKEN, CLEAN_TOKEN, write_registry


SCANNED_SUFFIXES = (".py", ".java", ".md", ".json", ".txt")


def _seed_branch(root: str, token: str) -> None:
    """Write a small multi-file tree containing ``token`` in one file."""

    (root / "src").mkdir(parents=True, exist_ok=True)
    (root / "docs").mkdir(parents=True, exist_ok=True)
    (root / "src" / "Main.java").write_text(
        "class Main { String s = \"%s\"; }\n" % token, encoding="utf-8"
    )
    (root / "docs" / "notes.md").write_text(
        "# Notes\n\nNothing here.\n", encoding="utf-8"
    )
    (root / "README.txt").write_text("plain readme\n", encoding="utf-8")


def test_blocked_branch_is_blocked(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    branch = tmp_path / "branch"
    _seed_branch(branch, BLOCKED_TOKEN)

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(branch), blocked)

    assert report.leaked
    assert report.files_scanned >= 3
    paths = {m.path for m in report.matches}
    assert any(p.endswith("Main.java") for p in paths)


def test_clean_branch_is_allowed(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    branch = tmp_path / "branch"
    _seed_branch(branch, CLEAN_TOKEN)

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(branch), blocked)

    assert not report.leaked
    assert report.matches == []
    assert report.files_scanned >= 3


def test_scan_skips_binary_and_unsupported_files(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "image.png").write_bytes(BLOCKED_TOKEN.encode("utf-8"))
    (branch / "code.py").write_text("x = 1\n", encoding="utf-8")

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(branch), blocked)

    assert not report.leaked
    assert report.files_scanned == 1


def test_scan_skips_orchestrator_directory(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    branch = tmp_path / "branch"
    (branch / ".eneik").mkdir(parents=True)
    (branch / ".eneik" / "record.json").write_text(
        BLOCKED_TOKEN, encoding="utf-8"
    )
    (branch / "ok.py").write_text("x = 1\n", encoding="utf-8")

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(branch), blocked)

    assert not report.leaked


def test_scan_reports_line_number_of_leak(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    branch = tmp_path / "branch"
    branch.mkdir()
    (branch / "f.py").write_text(
        "line one\nline two\n%s\nline four\n" % BLOCKED_TOKEN,
        encoding="utf-8",
    )

    blocked = guard.load_blocked_hashes(registry)
    report = guard.scan(str(branch), blocked)

    assert report.leaked
    assert report.matches[0].line == 3


def test_scan_is_deterministic_across_runs(tmp_path, blocked_digest):
    registry = write_registry(str(tmp_path / "r.json"), [blocked_digest])
    branch = tmp_path / "branch"
    _seed_branch(branch, BLOCKED_TOKEN)

    blocked = guard.load_blocked_hashes(registry)
    first = guard.scan(str(branch), blocked).as_dict()
    second = guard.scan(str(branch), blocked).as_dict()

    assert first == second
