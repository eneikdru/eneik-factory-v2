"""Integration tests for the blind SHA-256 entity leak guard.

Exercises the registry + scan integration on a real fixture tree: a branch
whose content contains a seeded blocked token must produce a blocked outcome,
and a clean branch must produce an allowed one. The registry is written to
disk as digests only, exactly as the shipped registry is.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import entity_leak_guard as guard  # noqa: E402


SEEDED_TOKEN = "seeded-blocked-entity"


@pytest.fixture()
def registry_path(tmp_path):
    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": [guard.sha256_hex(SEEDED_TOKEN)]}),
        encoding="utf-8",
    )
    return str(path)


@pytest.fixture()
def fixture_branch(tmp_path):
    """A small repository-shaped tree with several scannable surfaces."""
    root = tmp_path / "branch"
    (root / "src" / "main" / "java").mkdir(parents=True)
    (root / "docs").mkdir()
    (root / "src" / "main" / "java" / "Clean.java").write_text(
        "class Clean {\n    int value = 1;\n}\n", encoding="utf-8"
    )
    (root / "docs" / "notes.md").write_text(
        "# Notes\n\nNothing sensitive here.\n", encoding="utf-8"
    )
    return root


def test_clean_branch_is_allowed(registry_path, fixture_branch):
    blocked = guard.load_blocked_hashes(registry_path)
    report = guard.scan(str(fixture_branch), blocked)

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned >= 2
    assert report.registry_size == 1


def test_clean_branch_exit_code_is_zero(registry_path, fixture_branch):
    assert guard.main(
        ["--root", str(fixture_branch), "--registry", registry_path, "--quiet"]
    ) == 0


def test_seeded_blocked_token_blocks_the_branch(registry_path, fixture_branch):
    leaked_file = fixture_branch / "src" / "main" / "java" / "Leaky.java"
    leaked_file.write_text(
        "class Leaky {\n    String name = \"%s\";\n}\n" % SEEDED_TOKEN,
        encoding="utf-8",
    )

    blocked = guard.load_blocked_hashes(registry_path)
    report = guard.scan(str(fixture_branch), blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path.endswith("Leaky.java")
    assert match.line == 2


def test_seeded_blocked_token_exit_code_is_one(registry_path, fixture_branch):
    (fixture_branch / "docs" / "notes.md").write_text(
        "# Notes\n\n%s\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    assert guard.main(
        ["--root", str(fixture_branch), "--registry", registry_path, "--quiet"]
    ) == 1


def test_blocked_outcome_does_not_print_the_blocked_value(
    registry_path, fixture_branch, capsys
):
    (fixture_branch / "docs" / "notes.md").write_text(
        "# Notes\n\n%s\n" % SEEDED_TOKEN, encoding="utf-8"
    )

    exit_code = guard.main(
        ["--root", str(fixture_branch), "--registry", registry_path]
    )
    captured = capsys.readouterr()

    assert exit_code == 1
    assert SEEDED_TOKEN not in captured.out
    assert SEEDED_TOKEN not in captured.err
    assert "notes.md" in captured.out


def test_registry_without_the_seeded_digest_allows_the_branch(
    tmp_path, fixture_branch
):
    # Same tree, different registry: the outcome is driven by the registry, not
    # by the tree, which is what makes the gate meaningful.
    (fixture_branch / "docs" / "notes.md").write_text(
        "# Notes\n\n%s\n" % SEEDED_TOKEN, encoding="utf-8"
    )
    other_registry = tmp_path / "other.json"
    other_registry.write_text(
        json.dumps({"blocked_hashes": [guard.sha256_hex("unrelated-name")]}),
        encoding="utf-8",
    )

    assert guard.main(
        [
            "--root",
            str(fixture_branch),
            "--registry",
            str(other_registry),
            "--quiet",
        ]
    ) == 0
