"""Deterministic entity/slot registry for the anonymisation epic.

The registry is a pure function of its inputs: no clock, no randomness.
Entity codes are ENT-001..ENT-086 and slot codes are SLOT-00..SLOT-12.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Dict, Iterable, List, Mapping, Tuple

ENTITY_COUNT = 86
SLOT_COUNT = 13


class RegistryError(ValueError):
    """Raised when registry input violates the encoding contract."""


@dataclass(frozen=True)
class EntityRecord:
    """One anonymised ontological entity."""

    code: str
    slot: str
    tier: str
    base_weight: float
    weight_ceiling: float


_TIER_WEIGHTS: Mapping[str, Tuple[float, float]] = {
    "T1": (1.0, 1.5),
    "T2": (2.5, 4.0),
    "T3": (5.0, 8.0),
}


def entity_code(index: int) -> str:
    """Return the canonical ENT-XXX code for a 1-based entity index."""

    if not isinstance(index, int) or isinstance(index, bool):
        raise RegistryError("entity index must be an int")
    if index < 1 or index > ENTITY_COUNT:
        raise RegistryError(
            "entity index out of range: %r (expected 1..%d)" % (index, ENTITY_COUNT)
        )
    return "ENT-%03d" % index


def slot_code(index: int) -> str:
    """Return the canonical SLOT-XX code for a 0-based slot index."""

    if not isinstance(index, int) or isinstance(index, bool):
        raise RegistryError("slot index must be an int")
    if index < 0 or index >= SLOT_COUNT:
        raise RegistryError(
            "slot index out of range: %r (expected 0..%d)" % (index, SLOT_COUNT - 1)
        )
    return "SLOT-%02d" % index


def _tier_for(index: int) -> str:
    """Deterministic tier assignment: T3 modern, T2 transitional, T1 floor."""

    if index <= 20:
        return "T3"
    if index <= 50:
        return "T2"
    return "T1"


def build_registry() -> List[EntityRecord]:
    """Build the full ENT-001..ENT-086 registry deterministically."""

    records: List[EntityRecord] = []
    for index in range(1, ENTITY_COUNT + 1):
        tier = _tier_for(index)
        base, ceiling = _TIER_WEIGHTS[tier]
        records.append(
            EntityRecord(
                code=entity_code(index),
                slot=slot_code((index - 1) % SLOT_COUNT),
                tier=tier,
                base_weight=base,
                weight_ceiling=ceiling,
            )
        )
    return records


def registry_by_code(records: Iterable[EntityRecord]) -> Dict[str, EntityRecord]:
    """Index a registry by entity code, rejecting duplicates."""

    indexed: Dict[str, EntityRecord] = {}
    for record in records:
        if record.code in indexed:
            raise RegistryError("duplicate entity code: %s" % record.code)
        indexed[record.code] = record
    return indexed
