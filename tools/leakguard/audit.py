"""Audit integration: map a guard run to a blocked/allowed PR outcome.

This module is the seam between the pure guard and the PR gate. It is pure and
side-effect free so integration tests can drive it with fixture branches.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
from typing import Iterable, List, Sequence, Tuple

from tools.leakguard.guard import GuardResult, LeakGuard, exit_code_for


class AuditOutcome(str, Enum):
    ALLOWED = "allowed"
    BLOCKED = "blocked"
    MALFORMED = "malformed"


@dataclass
class AuditVerdict:
    outcome: AuditOutcome
    exit_code: int
    offending: List[Tuple[str, int]] = field(default_factory=list)
    diagnostics: List[str] = field(default_factory=list)

    @property
    def pr_allowed(self) -> bool:
        return self.outcome is AuditOutcome.ALLOWED


def evaluate_branch(
    guard: LeakGuard,
    files: Iterable[Tuple[str, Sequence[str]]],
    registry_malformed: Sequence[str] = (),
) -> AuditVerdict:
    """Evaluate a branch's files against the guard and registry.

    A branch is BLOCKED if any file contains a blocked token. A branch with a
    malformed registry is MALFORMED (never ALLOWED). Only a clean branch with a
    clean registry is ALLOWED.

    The returned ``offending`` list carries (path, line_number) pairs only; the
    blocked value is never included.
    """
    result: GuardResult = guard.scan_files(files)
    result.malformed.extend(registry_malformed)
    code = exit_code_for(result)
    offending = [(m.path, m.line_number) for m in result.matches]
    if result.blocked:
        outcome = AuditOutcome.BLOCKED
    elif result.has_malformed:
        outcome = AuditOutcome.MALFORMED
    else:
        outcome = AuditOutcome.ALLOWED
    return AuditVerdict(
        outcome=outcome,
        exit_code=code,
        offending=offending,
        diagnostics=list(result.malformed),
    )
