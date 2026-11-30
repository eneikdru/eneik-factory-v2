"""Audit / PR integration: map a guard outcome to a PR verdict.

A blocked guard outcome must produce a blocked PR; a clean outcome must
produce an allowed PR. The mapping is pure and total.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import List

from .leak_guard import GuardResult

VERDICT_ALLOWED = "allowed"
VERDICT_BLOCKED = "blocked"


@dataclass(frozen=True)
class PrVerdict:
    """PR-level verdict derived from a guard result."""

    verdict: str
    reason: str
    offending: List[str]

    @property
    def allowed(self) -> bool:
        return self.verdict == VERDICT_ALLOWED


def verdict_for(result: GuardResult) -> PrVerdict:
    """Map a GuardResult to a PR verdict without leaking blocked values."""

    if result.malformed_lines:
        return PrVerdict(
            verdict=VERDICT_BLOCKED,
            reason="malformed blocked-token file at lines: %s"
            % ",".join(str(n) for n in result.malformed_lines),
            offending=[],
        )
    if result.findings:
        offending = [
            "%s:%d" % (finding.path, finding.line_number)
            for finding in result.findings
        ]
        return PrVerdict(
            verdict=VERDICT_BLOCKED,
            reason="blocked token detected",
            offending=offending,
        )
    return PrVerdict(verdict=VERDICT_ALLOWED, reason="clean", offending=[])
