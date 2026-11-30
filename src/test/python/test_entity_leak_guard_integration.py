"""Integration tests for the registry + audit wiring of the leak guard.

BARCAN-TAG-06: a fixture branch with a seeded blocked token must produce a
blocked outcome; a clean branch must produce an allowed one. The guard is
driven through its real entry point against a real temporary git repository,
not through a mock, so a PASS here means the wiring actually ran.
"""

import importlib.util
import pathlib
import subprocess
import sys

import pytest


GUARD_PATH = pathlib.Path(__file__).resolve().parents[3] / "scripts" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    sys.modules["entity_leak_guard"] = module
    spec.loader.exec_module(module)
    return module


FIXED_SALT = "integration-salt-0001"
SEEDED_TOKEN = "ENT-042"


def _init_repo(path: pathlib.Path) -> None:
    subprocess.run(["git", "init", "-q"], cwd=path, check=True)
    subprocess.run(["git", "config", "user.email", "qa@example.invalid"], cwd=path, check=True)
    subprocess.run(["git", "config", "user.name", "QA"], cwd=path, check=True)


def _write_blocked_hashes(path: pathlib.Path, guard, token: str) -> None:
    digest = guard.salted_digest(token, FIXED_SALT)
    (path / "blocked_hashes.json").write_text(
        '{"salt": "' + FIXED_SALT + '", "hashes": ["' + digest + '"]}',
        encoding="utf-8",
    )


def test_seeded_blocked_token_produces_blocked_outcome(guard, tmp_path):
    _init_repo(tmp_path)
    _write_blocked_hashes(tmp_path, guard, SEEDED_TOKEN)
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "app.js").write_text(
        "const entity = \"" + SEEDED_TOKEN + "\";\n", encoding="utf-8"
    )

    result = guard.run_guard(repo_root=tmp_path, salt=FIXED_SALT)

    assert result.outcome == guard.OUTCOME_BLOCKED
    assert result.exit_code == guard.EXIT_LEAK
    assert any(m.file == "src/app.js" for m in result.matches)


def test_clean_branch_produces_allowed_outcome(guard, tmp_path):
    _init_repo(tmp_path)
    _write_blocked_hashes(tmp_path, guard, SEEDED_TOKEN)
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "app.js").write_text(
        "const entity = \"ENT-999\";\n", encoding="utf-8"
    )

    result = guard.run_guard(repo_root=tmp_path, salt=FIXED_SALT)

    assert result.outcome == guard.OUTCOME_ALLOWED
    assert result.exit_code == guard.EXIT_CLEAN
    assert result.matches == []


def test_malformed_blocked_hashes_produce_error_outcome(guard, tmp_path):
    _init_repo(tmp_path)
    (tmp_path / "blocked_hashes.json").write_text(
        '{"salt": "' + FIXED_SALT + '", "hashes": ["not-a-digest"]}',
        encoding="utf-8",
    )

    result = guard.run_guard(repo_root=tmp_path, salt=FIXED_SALT)

    assert result.outcome == guard.OUTCOME_ERROR
    assert result.exit_code == guard.EXIT_ERROR
