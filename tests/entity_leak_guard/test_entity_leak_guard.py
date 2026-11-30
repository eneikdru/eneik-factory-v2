"""Test pyramid for the blind SHA-256 entity leak guard.

Layers (BARCAN-TAG-06):
  * unit        - pure hashing, token extraction, registry validation,
                  exit-code mapping, and the injected-token falsification case.
  * integration - registry + recursive scan over a seeded fixture tree:
                  a blocked token yields a blocked outcome, a clean tree an
                  allowed one.
  * end-to-end  - the guard is executed as a real subprocess (the operator
                  journey) and must abort with a non-zero exit code while
                  reporting the offending file and line without ever printing
                  the blocked value.

Every fixture is deterministic: digests are derived from fixed literals and
no clock, RNG or network access is involved, so each test is either
reproducibly PASS or reproducibly FAIL.
"""

from __future__ import annotations

import importlib.util
import json
import os
import subprocess
import sys
from pathlib import Path

import pytest


# ---------------------------------------------------------------------------
# Module loading
# ---------------------------------------------------------------------------

REPO_ROOT = Path(__file__).resolve().parents[2]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"


def _load_guard_module():
    """Import scripts/entity_leak_guard.py by path (it is not a package)."""

    spec = importlib.util.spec_from_file_location(
        "entity_leak_guard_under_test", str(GUARD_PATH)
    )
    if spec is None or spec.loader is None:  # pragma: no cover - defensive
        raise RuntimeError("cannot load entity_leak_guard.py from %s" % GUARD_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


guard = _load_guard_module()


# Fixed literals used to build deterministic fixtures. These are synthetic
# tokens invented for the test; they are not real entity names.
BLOCKED_TOKEN = "ZzyzxQuorbex"
OTHER_TOKEN = "PlainOrdinaryWord"


def _digest(value: str) -> str:
    return guard.sha256_hex(value)


def _write_registry(path: Path, digests) -> Path:
    path.write_text(
        json.dumps({"blocked_hashes": list(digests)}, indent=2),
        encoding="utf-8",
    )
    return path


# ---------------------------------------------------------------------------
# Unit layer: pure hashing and matching logic
# ---------------------------------------------------------------------------


class TestHashing:
    def test_sha256_hex_is_lowercase_64_char_digest(self):
        digest = guard.sha256_hex(BLOCKED_TOKEN)
        assert len(digest) == 64
        assert digest == digest.lower()
        assert all(c in "0123456789abcdef" for c in digest)

    def test_sha256_hex_is_deterministic(self):
        assert guard.sha256_hex(BLOCKED_TOKEN) == guard.sha256_hex(BLOCKED_TOKEN)

    def test_sha256_hex_distinguishes_inputs(self):
        assert guard.sha256_hex(BLOCKED_TOKEN) != guard.sha256_hex(OTHER_TOKEN)

    def test_normalise_hash_lowercases_and_strips(self):
        raw = "  " + _digest(BLOCKED_TOKEN).upper() + "\n"
        assert guard.normalise_hash(raw) == _digest(BLOCKED_TOKEN)


class TestTokenExtraction:
    def test_single_tokens_are_yielded(self):
        tokens = list(guard.iter_candidate_tokens("alpha beta"))
        assert "alpha" in tokens
        assert "beta" in tokens

    def test_adjacent_pairs_are_yielded(self):
        tokens = list(guard.iter_candidate_tokens("alpha beta"))
        assert "alpha beta" in tokens

    def test_short_fragments_are_ignored(self):
        # The token regex requires at least two characters.
        assert list(guard.iter_candidate_tokens("a b c")) == []


class TestRegistryLoading:
    def test_loads_object_form(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        loaded = guard.load_blocked_hashes(str(registry))
        assert loaded == {_digest(BLOCKED_TOKEN)}

    def test_loads_bare_list_form(self, tmp_path):
        registry = tmp_path / "blocked.json"
        registry.write_text(json.dumps([_digest(BLOCKED_TOKEN)]), encoding="utf-8")
        assert guard.load_blocked_hashes(str(registry)) == {_digest(BLOCKED_TOKEN)}

    def test_missing_registry_raises(self, tmp_path):
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(tmp_path / "absent.json"))

    def test_malformed_json_raises(self, tmp_path):
        registry = tmp_path / "blocked.json"
        registry.write_text("{not json", encoding="utf-8")
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(registry))

    def test_plaintext_entry_is_rejected(self, tmp_path):
        # A registry that smuggles a plaintext name must be refused outright.
        registry = _write_registry(tmp_path / "blocked.json", [BLOCKED_TOKEN])
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(registry))

    def test_non_hex_entry_is_rejected(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", ["z" * 64])
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(registry))

    def test_non_string_entry_is_rejected(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [12345])
        with pytest.raises(guard.RegistryError):
            guard.load_blocked_hashes(str(registry))


class TestScanMatching:
    def test_clean_line_produces_no_match(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "this line is harmless\n",
            {_digest(BLOCKED_TOKEN)},
            "f.txt",
            1,
            report,
        )
        assert report.matches == []
        assert report.leaked is False

    def test_blocked_token_produces_match_without_plaintext(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "prefix %s suffix\n" % BLOCKED_TOKEN,
            {_digest(BLOCKED_TOKEN)},
            "f.txt",
            7,
            report,
        )
        assert len(report.matches) == 1
        match = report.matches[0]
        assert match.path == "f.txt"
        assert match.line == 7
        assert match.hash_prefix == _digest(BLOCKED_TOKEN)[: guard.HASH_PREFIX_LEN]
        # The match object must never carry the plaintext value.
        assert BLOCKED_TOKEN not in json.dumps(match.as_dict())

    def test_malformed_line_with_invalid_utf8_bytes_is_handled(self, tmp_path):
        # A file containing undecodable bytes must not crash the scan; the
        # guard opens with errors="replace" and keeps going.
        target = tmp_path / "binaryish.txt"
        target.write_bytes(b"\xff\xfe harmless \x00 %s\n" % BLOCKED_TOKEN.encode())
        report = guard.scan(str(tmp_path), {_digest(BLOCKED_TOKEN)})
        assert report.files_scanned == 1
        assert report.leaked is True

    def test_empty_line_is_handled(self):
        report = guard.ScanReport(registry_size=1)
        guard.scan_line("\n", {_digest(BLOCKED_TOKEN)}, "f.txt", 1, report)
        assert report.matches == []


class TestInjectedTokenFalsification:
    """Popper D008: actively try to break the guard, do not merely run it."""

    def test_token_split_across_adjacent_words_is_still_caught(self):
        # A blocked name written with a separator must still match via the
        # adjacent-pair candidate, otherwise the guard is trivially bypassed.
        spaced = "Zzyzx Quorbex"
        report = guard.ScanReport(registry_size=1)
        guard.scan_line(
            "value: %s\n" % spaced,
            {_digest(spaced)},
            "f.txt",
            1,
            report,
        )
        assert report.leaked is True

    def test_injected_token_in_otherwise_clean_tree_is_detected(self, tmp_path):
        clean = tmp_path / "clean.py"
        clean.write_text("print('hello')\n", encoding="utf-8")
        report = guard.scan(str(tmp_path), {_digest(BLOCKED_TOKEN)})
        assert report.leaked is False

        injected = tmp_path / "injected.py"
        injected.write_text("x = '%s'\n" % BLOCKED_TOKEN, encoding="utf-8")
        report = guard.scan(str(tmp_path), {_digest(BLOCKED_TOKEN)})
        assert report.leaked is True
        assert any(m.path.endswith("injected.py") for m in report.matches)

    def test_guard_does_not_match_unrelated_token(self, tmp_path):
        target = tmp_path / "other.py"
        target.write_text("y = '%s'\n" % OTHER_TOKEN, encoding="utf-8")
        report = guard.scan(str(tmp_path), {_digest(BLOCKED_TOKEN)})
        assert report.leaked is False


class TestExitCodeMapping:
    def test_clean_scan_returns_zero(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        root = tmp_path / "tree"
        root.mkdir()
        (root / "a.py").write_text("print('ok')\n", encoding="utf-8")
        code = guard.main(
            ["--root", str(root), "--registry", str(registry), "--quiet"]
        )
        assert code == 0

    def test_leak_returns_one(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        root = tmp_path / "tree"
        root.mkdir()
        (root / "a.py").write_text("x = '%s'\n" % BLOCKED_TOKEN, encoding="utf-8")
        code = guard.main(
            ["--root", str(root), "--registry", str(registry), "--quiet"]
        )
        assert code == 1

    def test_missing_registry_returns_two(self, tmp_path):
        root = tmp_path / "tree"
        root.mkdir()
        code = guard.main(
            [
                "--root",
                str(root),
                "--registry",
                str(tmp_path / "absent.json"),
                "--quiet",
            ]
        )
        assert code == 2

    def test_plaintext_registry_returns_two(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [BLOCKED_TOKEN])
        root = tmp_path / "tree"
        root.mkdir()
        code = guard.main(
            ["--root", str(root), "--registry", str(registry), "--quiet"]
        )
        assert code == 2


# ---------------------------------------------------------------------------
# Integration layer: registry + recursive scan over a fixture branch
# ---------------------------------------------------------------------------


class TestRegistryAuditIntegration:
    def _build_fixture_branch(self, base: Path, leaked: bool) -> Path:
        branch = base / ("branch-leak" if leaked else "branch-clean")
        (branch / "src").mkdir(parents=True)
        (branch / "docs").mkdir(parents=True)
        (branch / "src" / "module.py").write_text(
            "def handler():\n    return 1\n", encoding="utf-8"
        )
        (branch / "docs" / "notes.md").write_text(
            "# Notes\n\nNothing to see.\n", encoding="utf-8"
        )
        if leaked:
            (branch / "src" / "leaky.py").write_text(
                "CONFIG = '%s'\n" % BLOCKED_TOKEN, encoding="utf-8"
            )
        return branch

    def test_seeded_blocked_token_produces_blocked_outcome(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        branch = self._build_fixture_branch(tmp_path, leaked=True)
        blocked = guard.load_blocked_hashes(str(registry))
        report = guard.scan(str(branch), blocked)
        assert report.leaked is True
        assert report.files_scanned >= 3
        assert any(m.path.endswith("leaky.py") for m in report.matches)

    def test_clean_branch_produces_allowed_outcome(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        branch = self._build_fixture_branch(tmp_path, leaked=False)
        blocked = guard.load_blocked_hashes(str(registry))
        report = guard.scan(str(branch), blocked)
        assert report.leaked is False
        assert report.matches == []

    def test_report_serialisation_contains_no_plaintext(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        branch = self._build_fixture_branch(tmp_path, leaked=True)
        blocked = guard.load_blocked_hashes(str(registry))
        report = guard.scan(str(branch), blocked)
        serialised = json.dumps(report.as_dict())
        assert BLOCKED_TOKEN not in serialised
        assert BLOCKED_TOKEN not in guard.format_report(report)


# ---------------------------------------------------------------------------
# End-to-end layer: the operator journey via a real subprocess
# ---------------------------------------------------------------------------


class TestOperatorJourney:
    def _run_guard(self, root: Path, registry: Path):
        return subprocess.run(
            [
                sys.executable,
                str(GUARD_PATH),
                "--root",
                str(root),
                "--registry",
                str(registry),
            ],
            capture_output=True,
            text=True,
            cwd=str(REPO_ROOT),
            env={**os.environ, "PYTHONIOENCODING": "utf-8"},
        )

    def test_run_aborts_on_leak_and_reports_file_and_line(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        root = tmp_path / "repo"
        root.mkdir()
        offending = root / "offending.py"
        offending.write_text(
            "line one\nline two\nVALUE = '%s'\n" % BLOCKED_TOKEN,
            encoding="utf-8",
        )

        result = self._run_guard(root, registry)

        # The run must abort (non-zero) before any commit could happen.
        assert result.returncode == 1, result.stderr
        combined = result.stdout + result.stderr
        # The operator sees the offending file and line ...
        assert "offending.py" in combined
        assert ":3" in combined
        # ... but never the blocked value itself.
        assert BLOCKED_TOKEN not in combined

    def test_run_passes_on_clean_repository(self, tmp_path):
        registry = _write_registry(tmp_path / "blocked.json", [_digest(BLOCKED_TOKEN)])
        root = tmp_path / "repo"
        root.mkdir()
        (root / "clean.py").write_text("print('ok')\n", encoding="utf-8")

        result = self._run_guard(root, registry)

        assert result.returncode == 0, result.stderr
        assert "CLEAN" in result.stdout
        assert BLOCKED_TOKEN not in (result.stdout + result.stderr)

    def test_run_fails_loudly_on_missing_registry(self, tmp_path):
        root = tmp_path / "repo"
        root.mkdir()
        result = self._run_guard(root, tmp_path / "absent.json")
        assert result.returncode == 2
        assert "registry" in result.stderr.lower()
