"""Anonymisation leak-guard package.

Pure hashing/matching logic plus registry and audit integration used by the
local verification runner. No network, no wall-clock, no randomness.
"""

from tools.leakguard.guard import (
    EXIT_ALLOWED,
    EXIT_BLOCKED,
    EXIT_MALFORMED,
    GuardResult,
    LeakGuard,
    Match,
    exit_code_for,
)
from tools.leakguard.registry import AnonymisationRegistry, RegistryEntry
from tools.leakguard.audit import AuditOutcome, AuditVerdict, evaluate_branch

__all__ = [
    "EXIT_ALLOWED",
    "EXIT_BLOCKED",
    "EXIT_MALFORMED",
    "GuardResult",
    "LeakGuard",
    "Match",
    "exit_code_for",
    "AnonymisationRegistry",
    "RegistryEntry",
    "AuditOutcome",
    "AuditVerdict",
    "evaluate_branch",
]
