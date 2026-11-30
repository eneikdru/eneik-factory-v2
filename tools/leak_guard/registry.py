"""Anonymisation registry and audit integration.

The registry maps entity ids (ENT-001..ENT-086) to salted digests of the
real values they replace. It never stores the real value. The audit
integration turns a guard result into a PR outcome (allowed / blocked).
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Dict, Iterable, List, Optional

from tools.leak_guard.guard import (
    GuardConfig,
    GuardFinding,
    GuardResult,
    LeakGuard,
    digest_token,
    load_blocked_digests,
)


@dataclass(frozen=True)
class RegistryEntry:
    entity_id: str
    digest: str


class AnonymisationRegistry:
    """In-memory registry of anonymised entities."""

    def __init__(self, config: Optional[GuardConfig] = None) -> None:
        self._config = config or GuardConfig()
        self._entries: Dict[str, RegistryEntry] = {}

    @property
    def config(self) -> GuardConfig:
        return self._config

    def register(self, entity_id: str, value: str) -> RegistryEntry:
        if not entity_id.startswith("ENT-") or len(entity_id) != 7:
            raise ValueError("entity id must be ENT-NNN")
        entry = RegistryEntry(
            entity_id=entity_id,
            digest=digest_token(value, self._config.salt),
        )
        self._entries[entity_id] = entry
        return entry

    def entries(self) -> List[RegistryEntry]:
        return sorted(self._entries.values(), key=lambda e: e.entity_id)

    def blocked_digests(self) -> Dict[str, str]:
        return {entry.digest: entry.entity_id for entry in self._entries.values()}

    def load_from_lines(self, lines: Iterable[str]) -> List[GuardFinding]:
        digests, findings = load_blocked_digests(lines)
        for digest, entity_id in digests.items():
            self._entries[entity_id] = RegistryEntry(entity_id=entity_id, digest=digest)
        return findings

    def build_guard(self) -> LeakGuard:
        return LeakGuard(self.blocked_digests(), self._config)


@dataclass(frozen=True)
class AuditOutcome:
    """PR-level outcome derived from a guard result."""

    allowed: bool
    reason: str
    findings: List[GuardFinding]

    def render(self) -> str:
        if self.allowed:
            return "audit: allowed ({0})".format(self.reason)
        rendered = ["audit: blocked ({0})".format(self.reason)]
        rendered.extend(f.render() for f in self.findings)
        return "\n".join(rendered)


def audit_guard_result(result: GuardResult) -> AuditOutcome:
    """Map a guard result to a PR outcome.

    A blocked guard result always produces a blocked audit outcome; a clean
    result produces an allowed one. There is no third state.
    """
    if result.blocked:
        return AuditOutcome(
            allowed=False,
            reason="{0} blocked token(s) detected".format(len(result.findings)),
            findings=list(result.findings),
        )
    return AuditOutcome(allowed=True, reason="no blocked tokens detected", findings=[])
