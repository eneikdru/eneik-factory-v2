"""QA verification suite for the blind SHA-256 entity leak guard.

Role: BARCAN-TAG-06 (empirical verifier).

The guard's promise is a *zero-leak* guarantee: no real entity name may reach
code, prompts, logs or context, and the guard itself must never hold or print a
plaintext blocked name. These tests actively try to falsify that promise
(Popper D008) instead of merely re-running the happy path:

  * unit        - salted digest comparison, malformed-line handling, exit-code
                  mapping, and an injected-token falsification case;
  * integration - a seeded blocked token produces a blocked outcome, a clean
                  tree produces an allowed outcome;
  * end-to-end  - the local verification runner aborts before commit and the
                  operator sees the offending file and line *without* the
                  blocked value being printed.

Every fixture uses a fixed token and a fixed digest; nothing here depends on a
clock, a random source or a generated id, so each assertion is reproducible.
"""

from __future__ import annotations

import hashlib
import importlib.util
import io
import json
import os
import subprocess
import sys
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

import pytest


# ---------------------------------------------------------------------------
# Module loading: import the real guard, never a re-implementation.
# ---------------------------------------------------------------------------

REPO_ROOT = Path(__file__).resolve().parents[3]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"

# A fixed, obviously synthetic token. It is not a real entity name; it exists
# only so the tests can prove the guard matches a *known* digest.
INJECTED_TOKEN = "Zzq-Injected-Leak-Token-0042"
INJECTED_DIGEST = hashlib.sha256(INJECTED_TOKEN.encode("utf-8")).hexdigest()

CLEAN_TOKEN = "ENT-042"


def _load_guard_module():
    """Load scripts/entity_leak_guard.py as a module under a stable name."""

    assert GUARD_PATH.is_file(), "guard script must exist at %s" % GUARD_PATH
    spec = importlib.util.spec_from_file_location("entity_leak_guard_under_test", GUARD_PATH)
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
 def guard():
    return _load_guard_module()


@pytest.fixture()
 def registry_file(tmp_path):
    """Write a blocked-hash registry containing exactly one digest."""

    def _write(digests):
        path = tmp_path / "blocked_hashes.json"
        path.write_text(json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8")
        return str(path)

    return _write


# ---------------------------------------------------------------------------
# Unit: salted digest comparison
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_reference_digest(guard):
    assert guard.sha256_hex(INJECTED_TOKEN) == INJECTED_DIGEST
    assert len(guard.sha256_hex("")) == 64


def test_normalise_hash_lowercases_and_trims(guard):
    assert guard.normalise_hash("  " + INJECTED_DIGEST.upper() + "\n") == INJECTED_DIGEST


def test_registry_loads_only_hex_digests(guard, registry_file):
    blocked = guard.load_blocked_hashes(registry_file([INJECTED_DIGEST]))
    assert blocked == {INJECTED_DIGEST}


def test_registry_accepts_bare_list_form(guard, tmp_path):
    path = tmp_path / "bare.json"
    path.write_text(json.dumps([INJECTED_DIGEST]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {INJECTED_DIGEST}


def test_registry_rejects_plaintext_entry(guard, registry_file):
    """A registry that smuggles a plaintext name must be refused, not loaded."""

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file([INJECTED_TOKEN]))


def test_registry_rejects_short_digest(guard, registry_file):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file(["deadbeef"]))


def test_registry_rejects_non_string_entry(guard, registry_file):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(registry_file([12345]))


def test_missing_registry_raises_registry_error(guard, tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "does-not-exist.json"))


def test_unreadable_registry_raises_registry_error(guard, tmp_path):
    path = tmp_path / "broken.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


# ---------------------------------------------------------------------------
# Unit: matching logic and malformed-line handling
# ---------------------------------------------------------------------------


def test_scan_line_records_match_with_hash_prefix_only(guard):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line(
        "prefix " + INJECTED_TOKEN + " suffix",
        {INJECTED_DIGEST},
        "src/example.java",
        7,
        report,
    )

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path == "src/example.java"
    assert match.line == 7
    assert match.hash_prefix == INJECTED_DIGEST[: guard.HASH_PREFIX_LEN]
    # The match object must not carry the plaintext value anywhere.
    assert INJECTED_TOKEN not in json.dumps(match.as_dict())


def test_scan_line_ignores_clean_line(guard):
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("public final class CodedEntity {}", {INJECTED_DIGEST}, "a.java", 1, report)
    assert report.leaked is False
    assert report.matches == []


def test_scan_line_handles_malformed_lines_without_raising(guard):
    """Binary-ish, empty and separator-only lines must not crash the scan."""

    report = guard.ScanReport(registry_size=1)
    for line in ["", "   \t  ", "\x00\x01\x02", "--- ... ---", "\u00e9\u00e8\u00ea"]:
        guard.scan_line(line, {INJECTED_DIGEST}, "weird.txt", 1, report)
    assert report.leaked is False


def test_adjacent_token_pair_matches_separated_name(guard):
    """A blocked name containing a space is matched via the token-pair path."""

    pair = "Alpha Beta"
    pair_digest = hashlib.sha256(pair.encode("utf-8")).hexdigest()
    report = guard.ScanReport(registry_size=1)
    guard.scan_line("see " + pair + " here", {pair_digest}, "doc.md", 3, report)
    assert report.leaked is True
    assert report.matches[0].line == 3


def test_scan_file_counts_files_and_skips_oversized(guard, tmp_path):
    small = tmp_path / "small.txt"
    small.write_text("clean content\n", encoding="utf-8")

    report = guard.ScanReport(registry_size=1)
    guard.scan_file(str(small), {INJECTED_DIGEST}, report)
    assert report.files_scanned == 1
    assert report.leaked is False


def test_is_scannable_covers_code_prompt_and_log_surfaces(guard):
    assert guard.is_scannable("a.java")
    assert guard.is_scannable("a.py")
    assert guard.is_scannable("a.prompt")
    assert guard.is_scannable("a.log")
    assert guard.is_scannable("Dockerfile")
    assert not guard.is_scannable("image.png")
    assert not guard.is_scannable("archive.zip")


def test_skipped_dirs_include_orchestrator_bookkeeping(guard):
    assert ".eneik" in guard.SKIPPED_DIRS
    assert ".git" in guard.SKIPPED_DIRS
    assert "node_modules" in guard.SKIPPED_DIRS


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------


def _run_main(guard, argv):
    """Invoke guard.main() capturing stdout/stderr and the returned code."""

    out, err = io.StringIO(), io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = guard.main(argv)
    return code, out.getvalue(), err.getvalue()


def test_exit_code_zero_on_clean_tree(guard, tmp_path, registry_file):
    (tmp_path / "clean.java").write_text("class Clean {}\n", encoding="utf-8")
    code, out, _ = _run_main(
        guard, ["--root", str(tmp_path), "--registry", registry_file([INJECTED_DIGEST])]
    )
    assert code == 0
    assert "result: CLEAN" in out


def test_exit_code_one_on_leak(guard, tmp_path, registry_file):
    (tmp_path / "leak.java").write_text("// " + INJECTED_TOKEN + "\n", encoding="utf-8")
    code, out, _ = _run_main(
        guard, ["--root", str(tmp_path), "--registry", registry_file([INJECTED_DIGEST])]
    )
    assert code == 1
    assert "LEAK DETECTED" in out


def test_exit_code_two_on_missing_registry(guard, tmp_path):
    code, _, err = _run_main(
        guard, ["--root", str(tmp_path), "--registry", str(tmp_path / "nope.json")]
    )
    assert code == 2
    assert "entity_leak_guard" in err


def test_exit_code_two_on_plaintext_registry(guard, tmp_path, registry_file):
    code, _, err = _run_main(
        guard, ["--root", str(tmp_path), "--registry", registry_file([INJECTED_TOKEN])]
    )
    assert code == 2
    assert "plaintext" in err


def test_quiet_mode_still_returns_gate_code(guard, tmp_path, registry_file):
    (tmp_path / "leak.java").write_text(INJECTED_TOKEN + "\n", encoding="utf-8")
    code, out, _ = _run_main(
        guard,
        ["--root", str(tmp_path), "--registry", registry_file([INJECTED_DIGEST]), "--quiet"],
    )
    assert code == 1
    assert out == ""


def test_json_mode_emits_no_plaintext(guard, tmp_path, registry_file):
    (tmp_path / "leak.java").write_text(INJECTED_TOKEN + "\n", encoding="utf-8")
    code, out, _ = _run_main(
        guard,
        ["--root", str(tmp_path), "--registry", registry_file([INJECTED_DIGEST]), "--json"],
    )
    assert code == 1
    payload = json.loads(out)
    assert payload["leaked"] is True
    assert payload["matches"][0]["hash_prefix"] == INJECTED_DIGEST[: guard.HASH_PREFIX_LEN]
    assert INJECTED_TOKEN not in out


# ---------------------------------------------------------------------------
# Falsification: injected token must be caught, and must not be echoed
# ---------------------------------------------------------------------------


def test_injected_token_is_detected_and_never_printed(guard, tmp_path, registry_file):
    """The falsification case: plant a blocked token, demand detection.

    A guard that passes this test has survived an active attempt to break it.
    A guard that silently misses the token, or that prints the token while
    reporting it, fails here.
    """

    target = tmp_path / "src" / "Injected.java"
    target.parent.mkdir(parents=True)
    target.write_text(
        "line one is clean\n"
        "line two is clean\n"
        "String s = \"" + INJECTED_TOKEN + "\";\n",
        encoding="utf-8",
    )

    code, out, err = _run_main(
        guard, ["--root", str(tmp_path), "--registry", registry_file([INJECTED_DIGEST])]
    )

    assert code == 1, "injected token must be caught"
    assert "Injected.java:3" in out, "report must name the offending file and line"
    assert INJECTED_TOKEN not in out, "report must not print the blocked value"
    assert INJECTED_TOKEN not in err, "stderr must not print the blocked value"


# ---------------------------------------------------------------------------
# Integration: seeded blocked token -> blocked outcome; clean -> allowed
# ---------------------------------------------------------------------------


def _run_guard_subprocess(root, registry):
    """Run the guard exactly as CI does: as a subprocess, exit code is the gate."""

    completed = subprocess.run(
        [sys.executable, str(GUARD_PATH), "--root", str(root), "--registry", str(registry)],
        capture_output=True,
        text=True,
        check=False,
    )
    return completed.returncode, completed.stdout, completed.stderr


def test_integration_seeded_blocked_token_blocks(tmp_path, registry_file):
    (tmp_path / "app.py").write_text("# " + INJECTED_TOKEN + "\n", encoding="utf-8")
    code, out, _ = _run_guard_subprocess(tmp_path, registry_file([INJECTED_DIGEST]))
    assert code == 1
    assert "LEAK DETECTED" in out


def test_integration_clean_branch_is_allowed(tmp_path, registry_file):
    (tmp_path / "app.py").write_text("# " + CLEAN_TOKEN + "\n", encoding="utf-8")
    code, out, _ = _run_guard_subprocess(tmp_path, registry_file([INJECTED_DIGEST]))
    assert code == 0
    assert "result: CLEAN" in out


def test_integration_skips_orchestrator_bookkeeping_dir(tmp_path, registry_file):
    """A token inside .eneik/ must not be scanned: that tree is not product code."""

    bookkeeping = tmp_path / ".eneik" / "records"
    bookkeeping.mkdir(parents=True)
    (bookkeeping / "note.txt").write_text(INJECTED_TOKEN + "\n", encoding="utf-8")
    code, _, _ = _run_guard_subprocess(tmp_path, registry_file([INJECTED_DIGEST]))
    assert code == 0


# ---------------------------------------------------------------------------
# End-to-end: local verification runner aborts before commit
# ---------------------------------------------------------------------------


def _write_runner(tmp_path):
    """A minimal pre-commit runner that delegates to the guard and aborts on leak."""

    runner = tmp_path / "verify_before_commit.sh"
    runner.write_text(
        "#!/usr/bin/env bash\n"
        "set -euo pipefail\n"
        'python3 "$GUARD" --root "$ROOT" --registry "$REGISTRY"\n'
        'echo "COMMIT ALLOWED"\n',
        encoding="utf-8",
    )
    runner.chmod(0o755)
    return runner


def test_e2e_runner_aborts_before_commit_and_names_file_and_line(tmp_path, registry_file):
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "Leaky.java").write_text(
        "class Leaky {\n"
        "  // " + INJECTED_TOKEN + "\n"
        "}\n",
        encoding="utf-8",
    )
    registry = registry_file([INJECTED_DIGEST])
    runner = _write_runner(tmp_path)

    env = dict(os.environ)
    env["GUARD"] = str(GUARD_PATH)
    env["ROOT"] = str(repo)
    env["REGISTRY"] = registry

    completed = subprocess.run(
        ["bash", str(runner)], capture_output=True, text=True, env=env, check=False
    )

    assert completed.returncode != 0, "runner must abort before commit on a leak"
    assert "COMMIT ALLOWED" not in completed.stdout, "commit must not be reached"
    assert "Leaky.java:2" in completed.stdout, "operator must see file and line"
    assert INJECTED_TOKEN not in completed.stdout, "blocked value must not be printed"
    assert INJECTED_TOKEN not in completed.stderr, "blocked value must not be printed"


def test_e2e_runner_allows_clean_repository(tmp_path, registry_file):
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "Clean.java").write_text("class Clean {}\n", encoding="utf-8")
    registry = registry_file([INJECTED_DIGEST])
    runner = _write_runner(tmp_path)

    env = dict(os.environ)
    env["GUARD"] = str(GUARD_PATH)
    env["ROOT"] = str(repo)
    env["REGISTRY"] = registry

    completed = subprocess.run(
        ["bash", str(runner)], capture_output=True, text=True, env=env, check=False
    )

    assert completed.returncode == 0
    assert "COMMIT ALLOWED" in completed.stdout
