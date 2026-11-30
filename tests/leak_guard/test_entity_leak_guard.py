"""QA verification suite for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Test pyramid:
  * Unit        - pure hashing, registry parsing, token extraction, exit codes.
  * Integration - registry + recursive scan over a fixture tree with a seeded
                  blocked token (blocked PR outcome) and a clean tree (allowed).
  * E2E         - operator journey: run the guard as a CLI on a repo that
                  contains a leak; the run aborts (non-zero exit) before any
                  commit could happen and the operator sees the offending file
                  and line without the blocked value being printed.

Falsification stance (Popper): each test tries to make the guard fail. A green
run is a failed falsification attempt, not a proof of correctness.

Determinism: fixture content is fixed; no randomness, no wall-clock, no
network. The blocked plaintext is generated inside the test and only its
SHA-256 digest is written to the registry, so the repository never stores a
real blocked name.
"""

from __future__ import annotations

import hashlib
import importlib.util
import io
import json
import os
import sys
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

import pytest


# ---------------------------------------------------------------------------
# Module loading: import scripts/entity_leak_guard.py by path so the test does
# not depend on the repository being installed as a package.
# ---------------------------------------------------------------------------

REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    spec = importlib.util.spec_from_file_location("entity_leak_guard", GUARD_PATH)
    assert spec is not None and spec.loader is not None, (
        "could not build an import spec for %s" % GUARD_PATH
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------

# A synthetic blocked name. It is never committed: only its digest is written
# into the temporary registry created per test.
SEEDED_BLOCKED_NAME = "Zephyrion Quuxworthy"


def _digest(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@pytest.fixture()
 def blocked_registry(tmp_path: Path) -> Path:
    """Write a registry containing only the digest of the seeded name."""
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_digest(SEEDED_BLOCKED_NAME)]}),
        encoding="utf-8",
    )
    return registry


@pytest.fixture()
def clean_registry(tmp_path: Path) -> Path:
    """Write a registry whose digest matches nothing in the fixture tree."""
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_digest("unrelated-token-xyz")]}),
        encoding="utf-8",
    )
    return registry


@pytest.fixture()
def leaked_tree(tmp_path: Path) -> Path:
    """A fixture repository that contains the seeded blocked token."""
    root = tmp_path / "repo"
    (root / "src").mkdir(parents=True)
    (root / "src" / "leaky.py").write_text(
        "# harmless header\n"
        "value = '%s'\n" % SEEDED_BLOCKED_NAME,
        encoding="utf-8",
    )
    (root / "README.md").write_text("clean documentation\n", encoding="utf-8")
    return root


@pytest.fixture()
def clean_tree(tmp_path: Path) -> Path:
    """A fixture repository with no blocked token anywhere."""
    root = tmp_path / "repo"
    (root / "src").mkdir(parents=True)
    (root / "src" / "clean.py").write_text(
        "value = 'nothing to see here'\n", encoding="utf-8"
    )
    (root / "README.md").write_text("clean documentation\n", encoding="utf-8")
    return root


# ---------------------------------------------------------------------------
# Unit: hashing helpers
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_hashlib_reference() -> None:
    assert guard.sha256_hex("abc") == hashlib.sha256(b"abc").hexdigest()


def test_sha256_hex_is_utf8_and_lowercase() -> None:
    digest = guard.sha256_hex("Ünïcode")
    assert digest == hashlib.sha256("Ünïcode".encode("utf-8")).hexdigest()
    assert digest == digest.lower()
    assert len(digest) == 64


def test_normalise_hash_strips_and_lowercases() -> None:
    raw = "  " + "A" * 64 + "\n"
    assert guard.normalise_hash(raw) == "a" * 64


# ---------------------------------------------------------------------------
# Unit: registry loading and malformed-line handling
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_form(blocked_registry: Path) -> None:
    blocked = guard.load_blocked_hashes(str(blocked_registry))
    assert blocked == {_digest(SEEDED_BLOCKED_NAME)}


def test_load_blocked_hashes_accepts_bare_list(tmp_path: Path) -> None:
    registry = tmp_path / "list.json"
    registry.write_text(json.dumps([_digest("x")]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(registry)) == {_digest("x")}


def test_load_blocked_hashes_missing_file_raises(tmp_path: Path) -> None:
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path: Path) -> None:
    registry = tmp_path / "plain.json"
    registry.write_text(
        json.dumps({"blocked_hashes": ["not-a-digest"]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_hex_digest(tmp_path: Path) -> None:
    registry = tmp_path / "badhex.json"
    registry.write_text(
        json.dumps({"blocked_hashes": ["z" * 64]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path: Path) -> None:
    registry = tmp_path / "nonstr.json"
    registry.write_text(json.dumps({"blocked_hashes": [123]}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_malformed_json(tmp_path: Path) -> None:
    registry = tmp_path / "broken.json"
    registry.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_wrong_top_level_type(tmp_path: Path) -> None:
    registry = tmp_path / "scalar.json"
    registry.write_text(json.dumps("just-a-string"), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


# ---------------------------------------------------------------------------
# Unit: candidate token extraction and line matching
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_and_adjacent_pairs() -> None:
    tokens = list(guard.iter_candidate_tokens("alpha beta gamma"))
    assert "alpha" in tokens
    assert "beta" in tokens
    assert "gamma" in tokens
    assert "alpha beta" in tokens
    assert "beta gamma" in tokens


def test_iter_candidate_tokens_ignores_single_characters() -> None:
    tokens = list(guard.iter_candidate_tokens("a b c"))
    assert tokens == []


def test_scan_line_records_match_without_plaintext() -> None:
    blocked = {_digest(SEEDED_BLOCKED_NAME)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line(
        "x = '%s'\n" % SEEDED_BLOCKED_NAME,
        blocked,
        "fixture.py",
        7,
        report,
    )
    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "fixture.py"
    assert match.line == 7
    assert match.hash_prefix == _digest(SEEDED_BLOCKED_NAME)[: guard.HASH_PREFIX_LEN]
    # The match object must not carry the plaintext anywhere.
    assert SEEDED_BLOCKED_NAME not in json.dumps(match.as_dict())


def test_scan_line_clean_line_records_no_match() -> None:
    blocked = {_digest(SEEDED_BLOCKED_NAME)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("nothing here\n", blocked, "fixture.py", 1, report)
    assert report.leaked is False
    assert report.matches == []


# ---------------------------------------------------------------------------
# Unit: exit-code mapping via main()
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(
    clean_tree: Path, clean_registry: Path
) -> None:
    code = guard.main(
        ["--root", str(clean_tree), "--registry", str(clean_registry), "--quiet"]
    )
    assert code == 0


def test_main_returns_one_on_leak(leaked_tree: Path, blocked_registry: Path) -> None:
    code = guard.main(
        ["--root", str(leaked_tree), "--registry", str(blocked_registry), "--quiet"]
    )
    assert code == 1


def test_main_returns_two_on_missing_registry(
    clean_tree: Path, tmp_path: Path
) -> None:
    code = guard.main(
        [
            "--root",
            str(clean_tree),
            "--registry",
            str(tmp_path / "absent.json"),
            "--quiet",
        ]
    )
    assert code == 2


def test_main_returns_two_on_malformed_registry(
    clean_tree: Path, tmp_path: Path
) -> None:
    registry = tmp_path / "broken.json"
    registry.write_text("{not json", encoding="utf-8")
    code = guard.main(
        ["--root", str(clean_tree), "--registry", str(registry), "--quiet"]
    )
    assert code == 2


# ---------------------------------------------------------------------------
# Integration: registry + recursive scan over a fixture tree
# ---------------------------------------------------------------------------


def test_integration_seeded_blocked_token_produces_blocked_outcome(
    leaked_tree: Path, blocked_registry: Path
) -> None:
    blocked = guard.load_blocked_hashes(str(blocked_registry))
    report = guard.scan(str(leaked_tree), blocked)
    assert report.leaked is True
    assert report.files_scanned >= 2
    assert any(m.path.endswith("leaky.py") for m in report.matches)


def test_integration_clean_branch_produces_allowed_outcome(
    clean_tree: Path, clean_registry: Path
) -> None:
    blocked = guard.load_blocked_hashes(str(clean_registry))
    report = guard.scan(str(clean_tree), blocked)
    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned >= 2


def test_integration_skips_orchestrator_bookkeeping_dir(
    tmp_path: Path, blocked_registry: Path
) -> None:
    root = tmp_path / "repo"
    (root / ".eneik").mkdir(parents=True)
    (root / ".eneik" / "record.json").write_text(
        json.dumps({"note": SEEDED_BLOCKED_NAME}), encoding="utf-8"
    )
    (root / "clean.py").write_text("value = 1\n", encoding="utf-8")
    blocked = guard.load_blocked_hashes(str(blocked_registry))
    report = guard.scan(str(root), blocked)
    assert report.leaked is False


def test_integration_skips_binary_extensions(
    tmp_path: Path, blocked_registry: Path
) -> None:
    root = tmp_path / "repo"
    root.mkdir()
    (root / "image.png").write_bytes(SEEDED_BLOCKED_NAME.encode("utf-8"))
    blocked = guard.load_blocked_hashes(str(blocked_registry))
    report = guard.scan(str(root), blocked)
    assert report.leaked is False


# ---------------------------------------------------------------------------
# E2E: operator journey - run the guard as a CLI on a repo containing a leak
# ---------------------------------------------------------------------------


def test_e2e_operator_sees_offending_file_and_line_without_plaintext(
    leaked_tree: Path, blocked_registry: Path
) -> None:
    stdout = io.StringIO()
    stderr = io.StringIO()
    with redirect_stdout(stdout), redirect_stderr(stderr):
        code = guard.main(
            ["--root", str(leaked_tree), "--registry", str(blocked_registry)]
        )

    # The run aborts before any commit could happen: non-zero exit.
    assert code == 1

    out = stdout.getvalue()
    err = stderr.getvalue()

    # The operator sees the offending file and line.
    assert "leaky.py" in out
    assert ":2" in out
    assert "LEAK" in out
    assert "LEAK DETECTED" in out

    # The blocked value is never printed on any stream.
    assert SEEDED_BLOCKED_NAME not in out
    assert SEEDED_BLOCKED_NAME not in err


def test_e2e_json_report_is_plaintext_free(
    leaked_tree: Path, blocked_registry: Path
) -> None:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = guard.main(
            [
                "--root",
                str(leaked_tree),
                "--registry",
                str(blocked_registry),
                "--json",
            ]
        )
    assert code == 1
    payload = json.loads(stdout.getvalue())
    assert payload["leaked"] is True
    assert payload["matches"], "expected at least one match in the JSON report"
    assert SEEDED_BLOCKED_NAME not in stdout.getvalue()


def test_e2e_clean_repository_allows_commit(
    clean_tree: Path, clean_registry: Path
) -> None:
    stdout = io.StringIO()
    with redirect_stdout(stdout):
        code = guard.main(
            ["--root", str(clean_tree), "--registry", str(clean_registry)]
        )
    assert code == 0
    assert "result: CLEAN" in stdout.getvalue()


# ---------------------------------------------------------------------------
# Falsification: injected-token case
# ---------------------------------------------------------------------------


def test_injected_token_is_detected(tmp_path: Path) -> None:
    """Inject a fresh token into a clean tree and prove the guard catches it.

    This is the falsification case: we actively try to smuggle a blocked name
    past the guard by writing it into a file that did not exist when the
    registry was built.
    """
    injected = "InjectedTokenAlpha"
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_digest(injected)]}), encoding="utf-8"
    )

    root = tmp_path / "repo"
    root.mkdir()
    (root / "clean.py").write_text("value = 1\n", encoding="utf-8")

    blocked = guard.load_blocked_hashes(str(registry))
    assert guard.scan(str(root), blocked).leaked is False

    (root / "injected.py").write_text(
        "payload = '%s'\n" % injected, encoding="utf-8"
    )
    report = guard.scan(str(root), blocked)
    assert report.leaked is True
    assert any(m.path.endswith("injected.py") for m in report.matches)


def test_injected_token_exit_code_is_one(tmp_path: Path) -> None:
    injected = "InjectedTokenBeta"
    registry = tmp_path / "blocked_hashes.json"
    registry.write_text(
        json.dumps({"blocked_hashes": [_digest(injected)]}), encoding="utf-8"
    )
    root = tmp_path / "repo"
    root.mkdir()
    (root / "injected.py").write_text(
        "payload = '%s'\n" % injected, encoding="utf-8"
    )
    code = guard.main(
        ["--root", str(root), "--registry", str(registry), "--quiet"]
    )
    assert code == 1
