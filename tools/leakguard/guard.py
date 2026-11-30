"""Pure salted-digest leak guard.

Design notes (BARCAN-TAG-06):
- The guard never stores or prints the blocked value. It stores only a salted
  SHA-256 digest of each blocked token and reports matches by file and line.
- Malformed registry lines are not silently dropped: they are collected and
  surfaced as a distinct diagnostic status (Belnap four-valued diagnostics),
  never coerced into ALLOWED.
- Exit-code mapping is a pure function of the result so tests can assert it
  without spawning a process.
"""

from __future__ import annotations

import hashlib
import hmac
from dataclasses import dataclass, field
from typing import Iterable, List, Optional, Sequence, Tuple

EXIT_ALLOWED = 0
EXIT_BLOCKED = 1
EXIT_MALFORMED = 2


@dataclass(frozen=True)
class Match:
    """A single blocked-token hit. Never carries the blocked value itself."""

    path: str
    line_number: int
    digest: str


@dataclass
class GuardResult:
    """Outcome of a guard run.

    ``malformed`` holds human-readable diagnostics for registry lines that could
    not be parsed. A run with malformed lines is never reported as ALLOWED.
    """

    matches: List[Match] = field(default_factory=list)
    malformed: List[str] = field(default_factory=list)
    scanned_files: int = 0

    @property
    def blocked(self) -> bool:
        return bool(self.matches)

    @property
    def has_malformed(self) -> bool:
        return bool(self.malformed)

    @property
    def allowed(self) -> bool:
        return not self.blocked and not self.has_malformed


class LeakGuard:
    """Salted SHA-256 digest matcher.

    The salt is injected so tests are reproducible and so production callers can
    supply a per-environment salt. Digests are compared with ``hmac.compare_digest``
    to avoid timing side channels.
    """

    def __init__(self, salt: str, digests: Iterable[str]) -> None:
        if not salt:
            raise ValueError("salt must be non-empty")
        self._salt = salt
        self._digests = frozenset(d.strip().lower() for d in digests if d.strip())

    def digest(self, token: str) -> str:
        """Return the salted SHA-256 hex digest of ``token``."""
        payload = (self._salt + "\x00" + token).encode("utf-8")
        return hashlib.sha256(payload).hexdigest()

    def is_blocked(self, token: str) -> bool:
        candidate = self.digest(token)
        for known in self._digests:
            if hmac.compare_digest(candidate, known):
                return True
        return False

    def scan_lines(self, path: str, lines: Sequence[str]) -> List[Match]:
        """Scan ``lines`` for blocked tokens.

        Each line is tokenised on whitespace and common punctuation so a blocked
        value embedded in a sentence is still caught. The returned ``Match``
        objects carry only the path, line number and digest.
        """
        found: List[Match] = []
        for index, raw in enumerate(lines, start=1):
            for token in _tokenise(raw):
                if self.is_blocked(token):
                    found.append(
                        Match(path=path, line_number=index, digest=self.digest(token))
                    )
                    break
        return found

    def scan_files(self, files: Iterable[Tuple[str, Sequence[str]]]) -> GuardResult:
        result = GuardResult()
        for path, lines in files:
            result.scanned_files += 1
            result.matches.extend(self.scan_lines(path, lines))
        return result


def _tokenise(line: str) -> List[str]:
    """Split a line into candidate tokens on whitespace and punctuation."""
    out: List[str] = []
    current: List[str] = []
    for ch in line:
        if ch.isalnum() or ch in "_-.":
            current.append(ch)
        else:
            if current:
                out.append("".join(current))
                current = []
    if current:
        out.append("".join(current))
    return out


def exit_code_for(result: GuardResult) -> int:
    """Map a guard result to a deterministic process exit code.

    BLOCKED wins over MALFORMED: a real leak must never be masked by a parse
    diagnostic. MALFORMED is never mapped to ALLOWED.
    """
    if result.blocked:
        return EXIT_BLOCKED
    if result.has_malformed:
        return EXIT_MALFORMED
    return EXIT_ALLOWED
