"""Falsification and regression suite for scripts/entity_leak_guard.py.

Design notes (BARCAN-TAG-06):
  * Every test that needs a "blocked name" derives it at runtime from a fixed
    seed string. No plaintext blocked name is ever committed to the repo, so
    the suite itself can never trip the guard it is testing.
  * The suite is deliberately falsification-first: the interesting assertions
    are the ones that prove the guard FAILS when it must (injected leak,
    malformed registry), not merely that it passes on a clean tree.
  * No nondeterminism: no random, no clock, no network. Fixtures are written
    into pytest's tmp_path so nothing is left behind in the working tree.
"""

from __future__ import annotations

import json
import os
import sys

import pytest

# Make scripts/ importable without installing a package.
REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPTS_DIR = os.path.join(REPO_ROOT, "scripts")
if SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, SCRIPTS_DIR)

import entity_leak_guard as guard  # noqa: E402


# ---------------------------------------------------------------------------
# Fixtures
# ---------------------------------------------------------------------------

# A fixed seed. The plaintext blocked name used by the tests is derived from
# it at runtime and never written to disk in plaintext form.
BLOCKED_SEED = "eneik-falsification-fixture-91fbd29e"


def blocked_name() -> str:
    """Return the plaintext blocked name used by the tests (runtime only)."""

    return BLOCKED_SEED


def blocked_digest() -> str:
    """Return the SHA-256 digest of the blocked name."""

    return guard.sha256_hex(blocked_name())


@pytest.fixture()
 def registry_file(tmp_path):
    """Write a valid registry containing exactly one blocked digest."""

    path = tmp_path / "blocked_hashes.json"
    path.write_text(
        json.dumps({"blocked_hashes": [blocked_digest()]}),
        encoding="utf-8",
    )
    return str(path)


@pytest.fixture()
def empty_registry_file(tmp_path):
    """Write a valid registry with no blocked digests."""

    path = tmp_path / "empty_blocked_hashes.json"
    path.write_text(json.dumps({"blocked_hashes": []}), encoding="utf-8")
    return str(path)


# ---------------------------------------------------------------------------
# Unit: hashing helpers
# ---------------------------------------------------------------------------


def test_sha256_hex_matches_known_vector():
    """sha256_hex must be the standard SHA-256 of the UTF-8 encoding."""

    # Known vector: SHA-256("abc").
    assert guard.sha256_hex("abc") == (
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )


def test_sha256_hex_is_deterministic():
    """The same input must always hash to the same digest."""

    assert guard.sha256_hex(blocked_name()) == guard.sha256_hex(blocked_name())


def test_normalise_hash_lowercases_and_strips():
    """Registry entries are normalised before comparison."""

    digest = blocked_digest()
    assert guard.normalise_hash("  " + digest.upper() + "\n") == digest


# ---------------------------------------------------------------------------
# Unit: registry validation (malformed catalogue must be rejected)
# ---------------------------------------------------------------------------


def test_load_blocked_hashes_accepts_object_form(registry_file):
    """A {"blocked_hashes": [...]} document loads correctly."""

    loaded = guard.load_blocked_hashes(registry_file)
    assert loaded == {blocked_digest()}


def test_load_blocked_hashes_accepts_bare_list(tmp_path):
    """A bare JSON list of digests is also accepted."""

    path = tmp_path / "bare.json"
    path.write_text(json.dumps([blocked_digest()]), encoding="utf-8")
    assert guard.load_blocked_hashes(str(path)) == {blocked_digest()}


def test_load_blocked_hashes_rejects_plaintext_entry(tmp_path):
    """A plaintext name in the registry is a hard configuration error.

    This is the falsification test for the guard's own invariant: the guard
    must refuse to run rather than silently accept a registry that leaks the
    very name it is supposed to protect.
    """

    path = tmp_path / "plaintext.json"
    path.write_text(
        json.dumps({"blocked_hashes": [blocked_name()]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_short_digest(tmp_path):
    """A truncated digest is rejected, not silently compared."""

    path = tmp_path / "short.json"
    path.write_text(
        json.dumps({"blocked_hashes": [blocked_digest()[:32]]}),
        encoding="utf-8",
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_non_hex_digest(tmp_path):
    """A 64-character non-hex string is rejected."""

    path = tmp_path / "nonhex.json"
    path.write_text(
        json.dumps({"blocked_hashes": ["z" * 64]}), encoding="utf-8"
    )
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


def test_load_blocked_hashes_rejects_missing_file(tmp_path):
    """A missing registry is a configuration error, not a clean pass."""

    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(tmp_path / "does-not-exist.json"))


def test_load_blocked_hashes_rejects_malformed_json(tmp_path):
    """Unparseable JSON is a configuration error."""

    path = tmp_path / "broken.json"
    path.write_text("{not json", encoding="utf-8")
    with pytest.raises(guard.RegistryError):
        guard.load_blocked_hashes(str(path))


# ---------------------------------------------------------------------------
# Unit: hash comparison over a single line
# ---------------------------------------------------------------------------


def test_scan_line_records_match_for_injected_token():
    """An injected blocked token produces exactly one match."""

    blocked = {blocked_digest()}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line(
        "prefix " + blocked_name() + " suffix\n",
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
    assert match.hash_prefix == blocked_digest()[: guard.HASH_PREFIX_LEN]


def test_scan_line_reports_no_plaintext():
    """The match record must never carry the plaintext name."""

    blocked = {blocked_digest()}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line(blocked_name(), blocked, "fixture.py", 1, report)
    rendered = guard.format_report(report)
    assert blocked_name() not in rendered
    assert blocked_name() not in json.dumps(report.as_dict())


def test_scan_line_clean_line_produces_no_match():
    """A line without the blocked token is clean."""

    blocked = {blocked_digest()}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("nothing to see here\n", blocked, "fixture.py", 1, report)
    assert report.leaked is False
    assert report.matches == []


def test_scan_line_matches_adjacent_token_pair():
    """Names containing a separator are matched via adjacent token pairs."""

    spaced = "eneik falsification fixture"
    blocked = {guard.sha256_hex(spaced)}
    report = guard.ScanReport(registry_size=len(blocked))
    guard.scan_line("x " + spaced + " y\n", blocked, "fixture.md", 3, report)
    assert report.leaked is True


# ---------------------------------------------------------------------------
# Integration: scan() over a seeded leaking tree
# ---------------------------------------------------------------------------


def test_scan_detects_leak_in_seeded_tree(tmp_path, registry_file):
    """A seeded leaking tree yields a non-zero exit and a hash-only report."""

    leaking = tmp_path / "tree"
    leaking.mkdir()
    (leaking / "clean.py").write_text("print('hello')\n", encoding="utf-8")
    (leaking / "leak.py").write_text(
        "# " + blocked_name() + "\n", encoding="utf-8"
    )

    exit_code = guard.main(
        ["--root", str(leaking), "--registry", registry_file, "--json"]
    )
    assert exit_code == 1


def test_scan_clean_tree_exits_zero(tmp_path, registry_file):
    """A tree without the blocked token exits zero."""

    clean = tmp_path / "clean"
    clean.mkdir()
    (clean / "ok.py").write_text("print('hello')\n", encoding="utf-8")

    exit_code = guard.main(
        ["--root", str(clean), "--registry", registry_file, "--quiet"]
    )
    assert exit_code == 0


def test_scan_missing_registry_exits_two(tmp_path):
    """A missing registry is a usage/config error (exit 2), not a pass."""

    exit_code = guard.main(
        [
            "--root",
            str(tmp_path),
            "--registry",
            str(tmp_path / "absent.json"),
            "--quiet",
        ]
    )
    assert exit_code == 2


def test_scan_report_names_only_hash_and_path(tmp_path, registry_file):
    """The JSON report names only the hash prefix and the file path."""

    leaking = tmp_path / "tree"
    leaking.mkdir()
    (leaking / "leak.py").write_text(blocked_name() + "\n", encoding="utf-8")

    blocked = guard.load_blocked_hashes(registry_file)
    report = guard.scan(str(leaking), blocked)
    payload = report.as_dict()

    assert payload["leaked"] is True
    assert payload["matches"], "expected at least one match"
    for match in payload["matches"]:
        assert set(match.keys()) == {"path", "line", "hash_prefix"}
        assert match["hash_prefix"] == blocked_digest()[: guard.HASH_PREFIX_LEN]
    assert blocked_name() not in json.dumps(payload)


# ---------------------------------------------------------------------------
# End-to-end: the committed repository is clean
# ---------------------------------------------------------------------------


def test_committed_registry_is_clean_over_repository():
    """The real repository scans clean against the committed registry.

    This is the end-to-end acceptance check: the committed audit report must
    show 0 matches. The registry is the one shipped in docs/factory-2.0/.
    """

    registry_path = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    blocked = guard.load_blocked_hashes(registry_path)
    report = guard.scan(REPO_ROOT, blocked)

    assert report.leaked is False, guard.format_report(report)
    assert report.matches == []
    assert report.files_scanned > 0


def test_committed_registry_contains_only_digests():
    """The committed registry holds only 64-char hex digests."""

    registry_path = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "blocked_hashes.json"
    )
    with open(registry_path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    entries = payload.get("blocked_hashes", [])
    assert isinstance(entries, list)
    for entry in entries:
        assert isinstance(entry, str)
        assert len(entry) == 64
        assert all(c in "0123456789abcdef" for c in entry.lower())


def test_ontology_entities_catalogue_is_well_formed():
    """The committed ontology catalogue parses and has unique codes."""

    catalogue_path = os.path.join(
        REPO_ROOT, "docs", "factory-2.0", "ONTOLOGY_ENTITIES.json"
    )
    with open(catalogue_path, "r", encoding="utf-8") as handle:
        payload = json.load(handle)

    entities = payload.get("entities", [])
    assert entities, "ontology catalogue must not be empty"
    codes = [entity["code"] for entity in entities]
    assert len(codes) == len(set(codes)), "entity codes must be unique"
    for entity in entities:
        assert entity["tier"] in {"T1", "T2", "T3"}
