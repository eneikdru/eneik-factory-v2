"""PR-outcome gate integrating the anonymisation registry and leak guard.

Given a branch's changed files, the gate returns a blocked or allowed PR
outcome. It is the integration point exercised by the integration tests.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import List, Sequence

from anonymisation_registry import AnonymisationRegistry
from entity_leak_guard import Finding, scan_paths

OUTCOME_ALLOWED = "allowed"
OUTCOME_BLOCKED = "blocked"


@dataclass(frozen=True)
class GateResult:
    outcome: str
    findings: List[Finding] = field(default_factory=list)

    @property
    def blocked(self) -> bool:
        return self.outcome == OUTCOME_BLOCKED

    def render(self) -> str:
        if not self.findings:
            return f"PR outcome: {self.outcome}"
        lines = [f"PR outcome: {self.outcome}"]
        lines.extend(finding.render() for finding in self.findings)
        return "\n".join(lines)


def evaluate_branch(
    changed_files: Sequence[str],
    registry: AnonymisationRegistry,
) -> GateResult:
    """Evaluate a branch's changed files against the registry's blocked set."""
    findings = scan_paths(changed_files, registry.blocked_digests(), salt=registry.salt)
    if findings:
        return GateResult(outcome=OUTCOME_BLOCKED, findings=findings)
    return GateResult(outcome=OUTCOME_ALLOWED, findings=[])
