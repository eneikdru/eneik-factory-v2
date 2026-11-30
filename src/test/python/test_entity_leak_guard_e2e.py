"""End-to-end test of the operator journey for the local verification runner.

BARCAN-TAG-06: when the runner is executed on a repository containing a leak,
the run must abort before commit and the operator must see the offending file
and line WITHOUT the blocked value being printed. This is the redaction
invariant; it is asserted on captured stdout/stderr, not on an internal field.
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


FIXED_SALT = "e2e-salt-0001"
SEEDED_TOKEN = "ENT-042"


def _init_repo(path: pathlib.Path) -> None:
    subprocess.run(["git", "init", "-q"], cwd=path, check=True)
    subprocess.run(["git", "config", "user.email", "qa@example.invalid"], cwd=path, check=True)
    subprocess.run(["git", "config", "user.name", "QA"], cwd=path, check=True)


def test_runner_aborts_before_commit_and_redacts_blocked_value(guard, tmp_path, capsys):
    _init_repo(tmp_path)
    digest = guard.salted_digest(SEEDED_TOKEN, FIXED_SALT)
    (tmp_path / "blocked_hashes.json").write_text(
        '{"salt": "' + FIXED_SALT + '", "hashes": ["' + digest + '"]}',
        encoding="utf-8",
    )
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "app.js").write_text(
        "const entity = \"" + SEEDED_TOKEN + "\";\n", encoding="utf-8"
    )

    exit_code = guard.main(["--repo-root", str(tmp_path), "--salt", FIXED_SALT])
    captured = capsys.readouterr()
    output = captured.out + captured.err

    # The run aborts before commit.
    assert exit_code == guard.EXIT_LEAK
    # The operator sees the offending file and line.
    assert "src/app.js" in output
    assert ":1" in output
    # The blocked value is never printed.
    assert SEEDED_TOKEN not in output


def test_runner_allows_clean_repository(guard, tmp_path, capsys):
    _init_repo(tmp_path)
    digest = guard.salted_digest(SEEDED_TOKEN, FIXED_SALT)
    (tmp_path / "blocked_hashes.json").write_text(
        '{"salt": "' + FIXED_SALT + '", "hashes": ["' + digest + '"]}',
        encoding="utf-8",
    )
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "app.js").write_text(
        "const entity = \"ENT-999\";\n", encoding="utf-8"
    )

    exit_code = guard.main(["--repo-root", str(tmp_path), "--salt", FIXED_SALT])
    captured = capsys.readouterr()

    assert exit_code == guard.EXIT_CLEAN
    assert SEEDED_TOKEN not in (captured.out + captured.err)
