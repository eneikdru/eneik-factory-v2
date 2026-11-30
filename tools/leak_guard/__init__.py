"""Anonymisation leak-guard package.

Pure hashing/matching logic plus the registry and audit integration used by
the local verification runner. Nothing in this package prints a blocked
value: only entity ids, file paths and line numbers are ever surfaced.
"""

from tools.leak_guard.guard import (
    EXIT_CLEAN,
    EXIT_LEAK,
    EXIT_USAGE,
    GuardConfig,
    GuardFinding,
    GuardResult,
    LeakGuard,
    digest_token,
    load_blocked_digests,
    parse_blocked_line,
)
from tools.leak_guard.registry import AnonymisationRegistry, RegistryEntry

__all__ = [
    "EXIT_CLEAN",
    "EXIT_LEAK",
    "EXIT_USAGE",
    "GuardConfig",
    "GuardFinding",
    "GuardResult",
    "LeakGuard",
    "digest_token",
    "load_blocked_digests",
    "parse_blocked_line",
    "AnonymisationRegistry",
    "RegistryEntry",
]
