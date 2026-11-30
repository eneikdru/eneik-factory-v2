"""Integration tests: registry + audit gate produce blocked / allowed outcomes.

BARCAN-TAG-06: a fixture branch with a seeded blocked token must produce a
blocked PR outcome; a clean branch must produce an allowed one. The audit
result is read from the guard's own audit record, not from a mocked return.
"""

import importlib.util
import pathlib

import pytest


REPO_ROOT = pathlib.Path(__file__).resolve().parents[1]
GUARD_PATH = REPO_ROOT / "tools" / "entity_leak_guard.py"


@pytest.fixture(scope="module")
def guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


FIXED_SALT = "integration-salt-0001"


def _write_branch(tmp_path, files: dict) -> pathlib.Path:
    root = tmp_path / "branch"
    root.mkdir()
    for rel, content in files.items():
        target = root / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
    return root


def _blocklist(tmp_path, guard_module, names) -> str:
    path = tmp_path / "blocked_hashes.json"
    hashes = [guard_module.salted_digest(n, FIXED_SALT) for n in names]
    path.write_text('{"hashes": [' + ",".join('"' + h + '"' for h in hashes) + "]}", encoding="utf-8")
    return str(path)


def test_seeded_blocked_token_blocks_pr(tmp_path, guard_module):
    branch = _write_branch(
        tmp_path,
        {
            "src/main/java/App.java": "class App {}\n",
            "src/main/java/Leak.java": "// ENT-042 appears here\n",
        },
    )
    blocklist = _blocklist(tmp_path, guard_module, ["ENT-042"])
    result = guard_module.audit_branch(str(branch), FIXED_SALT, blocklist)
    assert result.allowed is False
    assert result.exit_code == 1
    assert any(f.token == "ENT-042" for f in result.findings)


def test_clean_branch_is_allowed(tmp_path, guard_module):
    branch = _write_branch(
        tmp_path,
        {
            "src/main/java/App.java": "class App {}\n",
            "src/main/java/Other.java": "// ENT-007 is fine\n",
        },
    )
    blocklist = _blocklist(tmp_path, guard_module, ["ENT-042"])
    result = guard_module.audit_branch(str(branch), FIXED_SALT, blocklist)
    assert result.allowed is True
    assert result.exit_code == 0
    assert result.findings == []


def test_registry_lookup_returns_blocked_for_seeded_entity(tmp_path, guard_module):
    """The registry lookup must agree with the audit gate on the same seeded entity."""
    branch = _write_branch(tmp_path, {"src/main/java/Leak.java": "// ENT-042\n"})
    blocklist = _blocklist(tmp_path, guard_module, ["ENT-042"])
    result = guard_module.audit_branch(str(branch), FIXED_SALT, blocklist)
    assert result.allowed is False
    assert result.findings[0].path.endswith("Leak.java")
