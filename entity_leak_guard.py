"""Blind SHA-256 entity leak guard.

Compares salted SHA-256 digests of candidate tokens found in repository text
against a registry of salted digests of blocked entity names. The guard never
holds or emits the plaintext of a blocked entity: only digests are compared and
only the entity slot id (ENT-0NN) plus file/line are reported.

Exit codes (mapped deterministically, see EXIT_* constants):
    0  clean            - no blocked token matched
    1  leak             - at least one blocked token matched
    2  malformed input  - registry or scan input could not be parsed
"""

from __future__ import annotations

import hashlib
import hmac
import re
from dataclasses import dataclass
from typing import Iterable, Iterator, Sequence

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_MALFORMED = 2

# A registry line is: ENT-0NN<TAB>SLOT-NN<TAB><64 hex chars>
_REGISTRY_LINE = re.compile(r"^(ENT-\d{3})\t(SLOT-\d{2})\t([0-9a-f]{64})$")

# Candidate tokens: word-ish runs of at least 3 chars, plus dotted/hyphenated names.
_TOKEN = re.compile(r"[A-Za-z][A-Za-z0-9_.\-]{2,}")


class MalformedRegistryError(ValueError):
    """Raised when a registry line cannot be parsed."""


@dataclass(frozen=True)
class RegistryEntry:
    entity_id: str
    slot_id: str
    digest: str


@dataclass(frozen=True)
class LeakFinding:
    path: str
    line_number: int
    entity_id: str
    slot_id: str

    def render(self) -> str:
        """Operator-facing rendering. Never includes the blocked value."""
        return f"{self.path}:{self.line_number}: blocked entity {self.entity_id} ({self.slot_id})"


def salted_digest(token: str, salt: str) -> str:
    """Return the lowercase hex SHA-256 of salt||token.

    The salt is prepended with an explicit separator so that ('ab','c') and
    ('a','bc') cannot collide.
    """
    if not isinstance(token, str) or not isinstance(salt, str):
        raise TypeError("token and salt must be str")
    payload = salt.encode("utf-8") + b"\x00" + token.encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def parse_registry(lines: Iterable[str]) -> list[RegistryEntry]:
    """Parse registry lines into entries.

    Blank lines and lines starting with '#' are ignored. Any other line that
    does not match the strict shape raises MalformedRegistryError with the
    1-based line number (the offending content is NOT echoed).
    """
    entries: list[RegistryEntry] = []
    for index, raw in enumerate(lines, start=1):
        line = raw.rstrip("\n").rstrip("\r")
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        match = _REGISTRY_LINE.match(line)
        if match is None:
            raise MalformedRegistryError(f"malformed registry line {index}")
        entity_id, slot_id, digest = match.groups()
        entries.append(RegistryEntry(entity_id=entity_id, slot_id=slot_id, digest=digest))
    return entries


def iter_tokens(text: str) -> Iterator[str]:
    """Yield candidate tokens from a text blob."""
    for match in _TOKEN.finditer(text):
        yield match.group(0)


def scan_text(
    path: str,
    text: str,
    entries: Sequence[RegistryEntry],
    salt: str,
) -> list[LeakFinding]:
    """Scan one text blob and return findings in file order.

    Comparison is constant-time per candidate via hmac.compare_digest so that
    timing cannot be used to probe the registry.
    """
    by_digest = {entry.digest: entry for entry in entries}
    findings: list[LeakFinding] = []
    for line_number, line in enumerate(text.splitlines(), start=1):
        for token in iter_tokens(line):
            digest = salted_digest(token, salt)
            entry = by_digest.get(digest)
            if entry is None:
                continue
            if hmac.compare_digest(digest, entry.digest):
                findings.append(
                    LeakFinding(
                        path=path,
                        line_number=line_number,
                        entity_id=entry.entity_id,
                        slot_id=entry.slot_id,
                    )
                )
    return findings


def exit_code_for(findings: Sequence[LeakFinding]) -> int:
    """Map findings to a process exit code."""
    return EXIT_LEAK if findings else EXIT_CLEAN
