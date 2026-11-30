"""QA pyramid for the blind SHA-256 entity leak guard.

Levels:
  * unit        - pure hashing / matching / registry parsing / exit mapping
  * integration - registry + audit fixture branches (blocked vs clean)
  * e2e         - local verification runner aborts before commit

Determinism: the salt is injected explicitly in every test; no wall-clock or
random source feeds any asserted path.
"""

from __future__ import annotations

import os
import subprocess
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import entity_leak_guard as guard  # noqa: E402

SALT = "test-salt-fixed-seed"
BLOCKED_TOKEN = "Zephyrion"
BLOCKED_ENTITY = "ENT-007"


def _registry_text(*tokens: str) -> str:
    lines = ["# entity digest registry"]
    for index, token in enumerate(tokens, start=1):
        lines.append(f"ENT-{index:03d} {guard.digest_token(token, SALT)}")
    return "\n".join(lines) + "\n"


@pytest.fixture()
def registry_file(tmp_path):
    path = tmp_path / "registry.txt"
    path.write_text(_registry_text(BLOCKED_TOKEN), encoding="utf-8")
    return str(path)


# ---------------------------------------------------------------------------
# Unit level
# ---------------------------------------------------------------------------


def test_digest_is_deterministic_and_salted():
    first = guard.digest_token(BLOCKED_TOKEN, SALT)
    second = guard.digest_token(BLOCKED_TOKEN, SALT)
    assert first == second
    assert len(first) == 64
    assert first != guard.digest_token(BLOCKED_TOKEN, "other-salt")


def test_digest_normalizes_case_and_whitespace():
    assert guard.digest_token("  Zephyrion ", SALT) == guard.digest_token("zephyrion", SALT)


def test_digest_rejects_non_string():
    with pytest.raises(TypeError):
        guard.digest_token(123, SALT)  # type: ignore[arg-type]


def test_parse_registry_skips_comments_and_blanks():
    digest = guard.digest_token(BLOCKED_TOKEN, SALT)
    registry = guard.parse_registry(["# header", "", f"ENT-007 {digest}", "   "])
    assert registry == {digest: "ENT-007"}


@pytest.mark.parametrize(
    "bad_line",
    [
        "ENT-007",
        "ENT-7 " + "a" * 64,
        "ENT-007 not-a-digest",
        "ENT-007 " + "a" * 64 + " extra",
    ],
)
def test_parse_registry_rejects_malformed_lines(bad_line):
    with pytest.raises(guard.MalformedRegistryError):
        guard.parse_registry([bad_line])


def test_scan_text_finds_blocked_token_with_line_number():
    registry = {guard.digest_token(BLOCKED_TOKEN, SALT): BLOCKED_ENTITY}
    text = "line one\nconst name = 'Zephyrion';\nline three\n"
    findings = guard.scan_text(text, registry, "src/app.js", SALT)
    assert len(findings) == 1
    assert findings[0].line_number == 2
    assert findings[0].entity_id == BLOCKED_ENTITY
    assert findings[0].path == "src/app.js"


def test_scan_text_is_clean_for_unrelated_text():
    registry = {guard.digest_token(BLOCKED_TOKEN, SALT): BLOCKED_ENTITY}
    assert guard.scan_text("nothing to see here\n", registry, "README.md", SALT) == []


def test_finding_render_never_contains_blocked_value():
    finding = guard.Finding(path="a.txt", line_number=3, entity_id=BLOCKED_ENTITY)
    rendered = finding.render()
    assert BLOCKED_TOKEN not in rendered
    assert BLOCKED_ENTITY in rendered
    assert "a.txt:3" in rendered


def test_exit_code_mapping():
    assert guard.ScanResult().exit_code == guard.EXIT_CLEAN
    assert guard.ScanResult(findings=[guard.Finding("a", 1, "ENT-001")]).exit_code == guard.EXIT_LEAK
    assert guard.ScanResult(malformed=["boom"]).exit_code == guard.EXIT_MALFORMED


def test_injected_token_falsification(tmp_path, registry_file):
    """Popper: actively try to smuggle a blocked token past the gate."""
    target = tmp_path / "injected.txt"
    target.write_text("harmless\nZEPHYRION\nharmless\n", encoding="utf-8")
    result = guard.scan_paths(str(tmp_path), guard.load_registry(registry_file), SALT)
    assert result.exit_code == guard.EXIT_LEAK
    assert any(f.entity_id == BLOCKED_ENTITY for f in result.findings)


# ---------------------------------------------------------------------------
# Integration level: registry + audit fixture branches
# ---------------------------------------------------------------------------


def _make_branch(root, files):
    for rel, content in files.items():
        path = root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
    return root


def test_blocked_branch_produces_blocked_outcome(tmp_path, registry_file):
    branch = _make_branch(
        tmp_path / "blocked",
        {"src/service.py": "def run():\n    return 'Zephyrion'\n"},
    )
    result = guard.scan_paths(str(branch), guard.load_registry(registry_file), SALT)
    assert result.exit_code == guard.EXIT_LEAK
    assert [f.entity_id for f in result.findings] == [BLOCKED_ENTITY]


def test_clean_branch_produces_allowed_outcome(tmp_path, registry_file):
    branch = _make_branch(
        tmp_path / "clean",
        {"src/service.py": "def run():\n    return 'ENT-007'\n"},
    )
    result = guard.scan_paths(str(branch), guard.load_registry(registry_file), SALT)
    assert result.exit_code == guard.EXIT_CLEAN
    assert result.findings == []


def test_skipped_directories_are_not_scanned(tmp_path, registry_file):
    branch = _make_branch(
        tmp_path / "skip",
        {"node_modules/pkg/index.js": "Zephyrion\n", "src/ok.py": "pass\n"},
    )
    result = guard.scan_paths(str(branch), guard.load_registry(registry_file), SALT)
    assert result.exit_code == guard.EXIT_CLEAN


# ---------------------------------------------------------------------------
# End-to-end level: local verification runner
# ---------------------------------------------------------------------------


def _run_guard(registry_path, root):
    return subprocess.run(
        [sys.executable, guard.__file__, "--registry", registry_path, "--root", root, "--salt", SALT],
        capture_output=True,
        text=True,
    )


def test_e2e_runner_aborts_on_leak_without_printing_value(tmp_path, registry_file):
    branch = _make_branch(
        tmp_path / "repo",
        {"src/leaky.py": "x = 1\ny = 'Zephyrion'\n"},
    )
    completed = _run_guard(registry_file, str(branch))
    assert completed.returncode == guard.EXIT_LEAK
    combined = completed.stdout + completed.stderr
    assert "src/leaky.py:2" in combined
    assert BLOCKED_ENTITY in combined
    assert BLOCKED_TOKEN not in combined


def test_e2e_runner_passes_on_clean_repo(tmp_path, registry_file):
    branch = _make_branch(tmp_path / "repo", {"src/clean.py": "x = 1\n"})
    completed = _run_guard(registry_file, str(branch))
    assert completed.returncode == guard.EXIT_CLEAN


def test_e2e_runner_reports_malformed_registry(tmp_path):
    bad = tmp_path / "bad_registry.txt"
    bad.write_text("this is not a registry line\n", encoding="utf-8")
    branch = _make_branch(tmp_path / "repo", {"src/clean.py": "x = 1\n"})
    completed = _run_guard(str(bad), str(branch))
    assert completed.returncode == guard.EXIT_MALFORMED


def test_e2e_runner_usage_error_on_missing_registry(tmp_path):
    completed = subprocess.run(
        [sys.executable, guard.__file__, "--root", str(tmp_path)],
        capture_output=True,
        text=True,
    )
    assert completed.returncode == guard.EXIT_USAGE
