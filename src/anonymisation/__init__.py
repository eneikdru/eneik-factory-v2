"""Anonymisation registry and blind leak-guard gate.

All ontological entities are encoded as ENT-001..ENT-086 with slots
SLOT-00..SLOT-12. Real names never appear in code, prompts, logs or context;
the guard compares salted SHA-256 digests only.
"""

from .registry import (
    ENTITY_COUNT,
    SLOT_COUNT,
    RegistryError,
    build_registry,
    entity_code,
    slot_code,
)
from .leak_guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_MALFORMED,
    GuardFinding,
    GuardResult,
    digest_token,
    load_blocked_digests,
    scan_lines,
    scan_text,
)

__all__ = [
    "ENTITY_COUNT",
    "SLOT_COUNT",
    "RegistryError",
    "build_registry",
    "entity_code",
    "slot_code",
    "EXIT_CLEAN",
    "EXIT_LEAK",
    "EXIT_MALFORMED",
    "GuardFinding",
    "GuardResult",
    "digest_token",
    "load_blocked_digests",
    "scan_lines",
    "scan_text",
]
