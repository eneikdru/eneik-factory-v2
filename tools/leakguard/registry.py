"""Anonymisation registry: ENT-001..ENT-086 across SLOT-00..SLOT-12.

The registry is the single source of truth for which entity identifiers are
legitimate. It stores only anonymised identifiers and salted digests of the
blocked real values; the real values never appear in this file.

Registry line format (one entry per line):

    ENT-001 SLOT-00 <salted-sha256-digest>

Blank lines and lines beginning with ``#`` are ignored. Any other line that does
not match the format is reported as malformed rather than dropped.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Iterable, List, Sequence, Tuple

ENTITY_COUNT = 86
SLOT_COUNT = 13  # SLOT-00 .. SLOT-12

_ENTITY_RE = re.compile(r"^ENT-(\d{3})$")
_SLOT_RE = re.compile(r"^SLOT-(\d{2})$")
_DIGEST_RE = re.compile(r"^[0-9a-f]{64}$")


@dataclass(frozen=True)
class RegistryEntry:
    entity: str
    slot: str
    digest: str


class AnonymisationRegistry:
    """Parsed registry with explicit malformed-line diagnostics."""

    def __init__(self, entries: Sequence[RegistryEntry], malformed: Sequence[str]) -> None:
        self._entries = list(entries)
        self._malformed = list(malformed)

    @property
    def entries(self) -> List[RegistryEntry]:
        return list(self._entries)

    @property
    def malformed(self) -> List[str]:
        return list(self._malformed)

    @property
    def digests(self) -> List[str]:
        return [entry.digest for entry in self._entries]

    def entity_ids(self) -> List[str]:
        return [entry.entity for entry in self._entries]

    def slot_ids(self) -> List[str]:
        return sorted({entry.slot for entry in self._entries})

    @classmethod
    def parse(cls, lines: Iterable[str]) -> "AnonymisationRegistry":
        entries: List[RegistryEntry] = []
        malformed: List[str] = []
        for index, raw in enumerate(lines, start=1):
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            parts = line.split()
            if len(parts) != 3:
                malformed.append(f"line {index}: expected 3 fields, got {len(parts)}")
                continue
            entity, slot, digest = parts
            if not _ENTITY_RE.match(entity):
                malformed.append(f"line {index}: bad entity id {entity!r}")
                continue
            if not _SLOT_RE.match(slot):
                malformed.append(f"line {index}: bad slot id {slot!r}")
                continue
            if not _DIGEST_RE.match(digest.lower()):
                malformed.append(f"line {index}: bad digest")
                continue
            entries.append(RegistryEntry(entity=entity, slot=slot, digest=digest.lower()))
        return cls(entries, malformed)

    @classmethod
    def from_pairs(cls, pairs: Iterable[Tuple[str, str, str]]) -> "AnonymisationRegistry":
        """Build a registry from (entity, slot, digest) triples, validating each."""
        lines = [f"{entity} {slot} {digest}" for entity, slot, digest in pairs]
        return cls.parse(lines)

    def coverage(self) -> Tuple[int, int]:
        """Return (distinct entities, distinct slots) present in the registry."""
        return len(set(self.entity_ids())), len(set(self.slot_ids()))
