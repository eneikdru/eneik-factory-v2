"""Anonymisation registry: ENT-001..ENT-086 with SLOT-00..SLOT-12.

The registry stores only coded identifiers. It never stores or exposes a
real entity name; the only link to a real name is a salted digest, which is
what the blind leak guard compares against.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Dict, Iterable, List, Optional

from entity_leak_guard import DEFAULT_SALT, digest_token

ENTITY_COUNT = 86
SLOT_COUNT = 13  # SLOT-00 .. SLOT-12 inclusive


def entity_code(index: int) -> str:
    """Return the canonical ENT-xxx code for a 1-based index."""
    if not 1 <= index <= ENTITY_COUNT:
        raise ValueError(f"entity index out of range: {index}")
    return f"ENT-{index:03d}"


def slot_code(index: int) -> str:
    """Return the canonical SLOT-xx code for a 0-based index."""
    if not 0 <= index < SLOT_COUNT:
        raise ValueError(f"slot index out of range: {index}")
    return f"SLOT-{index:02d}"


@dataclass(frozen=True)
class RegistryEntry:
    code: str
    slot: str
    digest: str


class AnonymisationRegistry:
    """In-memory registry of coded entities and their salted digests."""

    def __init__(self, salt: str = DEFAULT_SALT) -> None:
        self._salt = salt
        self._entries: Dict[str, RegistryEntry] = {}

    @property
    def salt(self) -> str:
        return self._salt

    def register(self, code: str, slot: str, real_name: str) -> RegistryEntry:
        """Register a coded entity. The real name is hashed and discarded."""
        if not code.startswith("ENT-"):
            raise ValueError(f"invalid entity code: {code}")
        if not slot.startswith("SLOT-"):
            raise ValueError(f"invalid slot code: {slot}")
        entry = RegistryEntry(
            code=code,
            slot=slot,
            digest=digest_token(real_name, salt=self._salt),
        )
        self._entries[code] = entry
        return entry

    def get(self, code: str) -> Optional[RegistryEntry]:
        return self._entries.get(code)

    def codes(self) -> List[str]:
        return sorted(self._entries.keys())

    def blocked_digests(self) -> List[str]:
        """Digests the leak guard must treat as blocked."""
        return sorted({entry.digest for entry in self._entries.values()})

    def slot_for(self, code: str) -> Optional[str]:
        entry = self._entries.get(code)
        return entry.slot if entry else None

    def entries_in_slot(self, slot: str) -> List[RegistryEntry]:
        return [e for e in self._entries.values() if e.slot == slot]


def build_full_registry(
    real_names: Iterable[str],
    salt: str = DEFAULT_SALT,
) -> AnonymisationRegistry:
    """Build a registry covering ENT-001..ENT-086 across SLOT-00..SLOT-12.

    `real_names` supplies the plaintext names in registration order; they are
    hashed immediately and never retained by the registry.
    """
    names = list(real_names)
    if len(names) != ENTITY_COUNT:
        raise ValueError(
            f"expected {ENTITY_COUNT} real names, got {len(names)}"
        )
    registry = AnonymisationRegistry(salt=salt)
    for offset, name in enumerate(names):
        index = offset + 1
        registry.register(
            code=entity_code(index),
            slot=slot_code(offset % SLOT_COUNT),
            real_name=name,
        )
    return registry
