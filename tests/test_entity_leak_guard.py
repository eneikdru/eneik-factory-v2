"""Test suite for scripts/entity_leak_guard.py (BARCAN-TAG-06).

Pyramid:
  * unit        - hashing, registry loading, token extraction, exit-code mapping
  * integration - registry + scan over a fixture tree (blocked vs clean)
  * end-to-end  - the real CLI as a subprocess on a leaking repository

Every fixture is created under pytest's ``tmp_path``; nothing is written into
the repository, so no generated artifact can be committed.

The falsification case (Popper D008) is the injected-token test: it seeds a
known token, hashes it into a temporary registry, and asserts the guard turns
red at the exact file and line. A suite that never tries to break the guard
proves nothing about the guard.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[1]
GUARD_PATH = REPO_ROOT / "scripts" / "entity_leak_guard.py"

# Import the guard as a module so unit tests exercise the real functions.
sys.path.insert(0, str(REPO_ROOT / "scripts"))
import entity_leak_guard as guard  # noqa: E402


# A fixed, obviously synthetic token used only inside temporary fixtures.
# It is never written into the repository tree.
INJECTED_TOKEN = "Zzq-Injected-Leak-Token-4711"


def _sha256(value: str) -> str:
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _write_registry(path: Path, digests) -> Path:
    path.write_text(
        json.dumps({"blocked_hashes": list(digests)}), encoding="utf-8"
    )
    return path


def _run_guard(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [sys.executable, str(GUARD_PATH), *args],
        capture_output=True,
        text=True,
        cwd=str(REPO_ROOT),
    )


# ---------------------------------------------------------------------------
# Unit: hashing helpers
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_hashlib():
    assert guard.sha256_hex("abc") == hashlib.sha256(b"abc").hexdigest()
    assert guard.sha256_hex("") == hashlib.sha256(b"").hexdigest()


def test_sha256_hex_is_lowercase_hex_of_length_64():
    digest = guard.sha256_hex("some value")
    assert len(digest) == 64
    assert digest == digest.lower()
    assert all(c in "0123456789abcdef" for c in digest)


def test_normalise_hash_strips_and_lowercases():
    assert guard.normalise_hash("  ABCDEF  ") == "abcdef"


# ---------------------------------------------------------------------------
# Unit: registry loading (malformed-line handling)
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_form(tmp_path):
    digest = _sha256("alpha")
    registry = _write_registry(tmp_path / "reg.json", [digest])
    assert guard.load_blocked_hashes(str(registry)) == {digest}


def test_load_blocked_hashes_accepts_bare_list_form(tmp_path):
    digest = _sha256("beta")
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps([digest]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(registry)) == {digest}


def test_load_blocked_hashes_normalises_uppercase_entries(tmp_path):
    digest = _sha256("gamma")
    registry = _write_registry(tmp_path / "reg.json", [digest.upper()])
    assert guard.load_blocked_hashes(str(registry)) == {digest}


def test_load_blocked_hashes_missing_file_raises(tmp_path):
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "absent.json"))


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    registry = _write_registry(tmp_path / "reg.json", ["not-a-digest"])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_hex_digest(tmp_path):
    bad = "z" * 64
    registry = _write_registry(tmp_path / "reg.json", [bad])
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_non_string_entry(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps({"blocked_hashes": [123]}), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_unreadable_json(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


def test_load_blocked_hashes_rejects_wrong_top_level_type(tmp_path):
    registry = tmp_path / "reg.json"
    registry.write_text(json.dumps("a string"), encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(registry))


# ---------------------------------------------------------------------------
# Unit: candidate extraction and scannability
# ---------------------------------------------------------------------------


def test_iter_candidate_tokens_yields_single_tokens():
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha" in tokens
    assert "beta" in tokens


def test_iter_candidate_tokens_yields_adjacent_pairs():
    tokens = list(guard.iter_candidate_tokens("alpha beta"))
    assert "alpha beta" in tokens


def test_iter_candidate_tokens_ignores_single_characters():
    tokens = list(guard.iter_candidate_tokens("a b c"))
    assert tokens == []


def test_is_scannable_accepts_known_extensions():
    assert guard.is_scannable("x.py")
    assert guard.is_scannable("x.java")
    assert guard.is_scannable("x.md")


def test_is_scannable_accepts_known_basenames():
    assert guard.is_scannable("Dockerfile")
    assert guard.is_scannable(".env")


def test_is_scannable_rejects_binary_extensions():
    assert not guard.is_scannable("image.png")
    assert not guard.is_scannable("archive.zip")


def test_is_scannable_rejects_unknown_extension():
    assert not guard.is_scannable("thing.unknownext")


# ---------------------------------------------------------------------------
# Unit: exit-code mapping
# ---------------------------------------------------------------------------


def test_main_returns_zero_on_clean_tree(tmp_path):
    (tmp_path / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", [_sha256("absent-token")])
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(registry), "--quiet"]
    )
    assert code == 0


def test_main_returns_one_on_leak(tmp_path):
    (tmp_path / "leak.py").write_text("value = '%s'\n" % INJECTED_TOKEN, encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", [_sha256(INJECTED_TOKEN)])
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(registry), "--quiet"]
    )
    assert code == 1


def test_main_returns_two_on_missing_registry(tmp_path):
    code = guard.main(
        [
            "--root",
            str(tmp_path),
            "--registry",
            str(tmp_path / "absent.json"),
            "--quiet",
        ]
    )
    assert code == 2


def test_main_returns_two_on_malformed_registry(tmp_path):
    registry = _write_registry(tmp_path / "reg.json", ["plaintext-name"])
    code = guard.main(
        ["--root", str(tmp_path), "--registry", str(registry), "--quiet"]
    )
    assert code == 2


# ---------------------------------------------------------------------------
# Integration: registry + scan over a fixture tree
# ---------------------------------------------------------------------------


def test_scan_flags_seeded_blocked_token(tmp_path):
    target = tmp_path / "src" / "module.py"
    target.parent.mkdir(parents=True)
    target.write_text("first line\nsecond = '%s'\n" % INJECTED_TOKEN, encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is True
    assert len(report.matches) == 1
    match = report.matches[0]
    assert match.path.endswith(os.path.join("src", "module.py"))
    assert match.line == 2
    assert match.hash_prefix == _sha256(INJECTED_TOKEN)[: guard.HASH_PREFIX_LEN]


def test_scan_allows_clean_tree(tmp_path):
    (tmp_path / "src").mkdir()
    (tmp_path / "src" / "module.py").write_text("print('clean')\n", encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is False
    assert report.matches == []
    assert report.files_scanned == 1


def test_scan_skips_binary_and_unknown_files(tmp_path):
    (tmp_path / "image.png").write_bytes(b"\x89PNG\r\n")
    (tmp_path / "notes.unknownext").write_text(INJECTED_TOKEN, encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is False
    assert report.files_scanned == 0


def test_scan_skips_orchestrator_bookkeeping_dir(tmp_path):
    bookkeeping = tmp_path / ".eneik" / "records"
    bookkeeping.mkdir(parents=True)
    (bookkeeping / "note.md").write_text(INJECTED_TOKEN, encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)

    assert report.leaked is False


def test_scan_accepts_explicit_file_list(tmp_path):
    included = tmp_path / "included.py"
    included.write_text(INJECTED_TOKEN, encoding="utf-8")
    excluded = tmp_path / "excluded.py"
    excluded.write_text(INJECTED_TOKEN, encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked, files=[str(included)])

    assert report.leaked is True
    assert len(report.matches) == 1
    assert report.matches[0].path == str(included)


def test_format_report_never_contains_plaintext(tmp_path):
    target = tmp_path / "leak.py"
    target.write_text(INJECTED_TOKEN, encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    report = guard.scan(str(tmp_path), blocked)
    rendered = guard.format_report(report)

    assert INJECTED_TOKEN not in rendered
    assert "LEAK" in rendered
    assert "LEAK DETECTED" in rendered


def test_report_as_dict_never_contains_plaintext(tmp_path):
    target = tmp_path / "leak.py"
    target.write_text(INJECTED_TOKEN, encoding="utf-8")

    blocked = {_sha256(INJECTED_TOKEN)}
    payload = guard.scan(str(tmp_path), blocked).as_dict()
    serialised = json.dumps(payload)

    assert INJECTED_TOKEN not in serialised
    assert payload["leaked"] is True


# ---------------------------------------------------------------------------
# End-to-end: the real CLI as a subprocess
# ---------------------------------------------------------------------------


def test_cli_aborts_on_leaking_repository(tmp_path):
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    offending = repo / "src" / "config.py"
    offending.write_text(
        "# header\nsecret = '%s'\n" % INJECTED_TOKEN, encoding="utf-8"
    )
    registry = _write_registry(tmp_path / "reg.json", [_sha256(INJECTED_TOKEN)])

    result = _run_guard("--root", str(repo), "--registry", str(registry))

    assert result.returncode == 1, result.stderr
    assert "LEAK" in result.stdout
    assert "config.py:2" in result.stdout
    assert INJECTED_TOKEN not in result.stdout
    assert INJECTED_TOKEN not in result.stderr


def test_cli_passes_on_clean_repository(tmp_path):
    repo = tmp_path / "repo"
    (repo / "src").mkdir(parents=True)
    (repo / "src" / "config.py").write_text("value = 1\n", encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", [_sha256(INJECTED_TOKEN)])

    result = _run_guard("--root", str(repo), "--registry", str(registry))

    assert result.returncode == 0, result.stderr
    assert "CLEAN" in result.stdout


def test_cli_json_output_is_plaintext_free(tmp_path):
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "leak.py").write_text(INJECTED_TOKEN, encoding="utf-8")
    registry = _write_registry(tmp_path / "reg.json", [_sha256(INJECTED_TOKEN)])

    result = _run_guard(
        "--root", str(repo), "--registry", str(registry), "--json"
    )

    assert result.returncode == 1, result.stderr
    payload = json.loads(result.stdout)
    assert payload["leaked"] is True
    assert INJECTED_TOKEN not in result.stdout


def test_cli_usage_error_exit_code(tmp_path):
    result = _run_guard(
        "--root", str(tmp_path), "--registry", str(tmp_path / "absent.json")
    )
    assert result.returncode == 2


def test_repository_registry_is_digest_only():
    """The shipped registry must never carry a plaintext entry."""

    registry_path = REPO_ROOT / "docs" / "factory-2.0" / "blocked_hashes.json"
    payload = json.loads(registry_path.read_text(encoding="utf-8"))
    entries = payload.get("blocked_hashes", [])
    for entry in entries:
        assert isinstance(entry, str)
        assert len(entry) == 64
        assert all(c in "0123456789abcdef" for c in entry.lower())
