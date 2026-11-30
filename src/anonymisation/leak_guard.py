"""Blind SHA-256 leak-guard gate.

The guard never stores or prints a blocked value. It compares salted SHA-256
digests of candidate tokens against a digest set loaded from a blocked-token
file. Malformed blocked-token lines are reported by line number only.
"""

from __future__ import annotations

import hashlib
import re
from dataclasses import dataclass, field
from typing import Iterable, List, Optional, Sequence, Set, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_MALFORMED = 2

_TOKEN_RE = re.compile(r"[A-Za-z0-9_\-]{3,}")


@dataclass(frozen=True)
class GuardFinding:
    """A single leak finding. The blocked value is never included."""

    path: str
    line_number: int
    digest: str


@dataclass
class GuardResult:
    """Aggregate guard outcome with deterministic exit-code mapping."""

    findings: List[GuardFinding] = field(default_factory=list)
    malformed_lines: List[int] = field(default_factory=list)

    @property
    def exit_code(self) -> int:
        if self.malformed_lines:
            return EXIT_MALFORMED
        if self.findings:
            return EXIT_LEAK
        return EXIT_CLEAN

    @property
    def blocked(self) -> bool:
        return self.exit_code != EXIT_CLEAN


def digest_token(token: str, salt: str) -> str:
    """Return the salted SHA-256 hex digest of a token."""

    if not isinstance(token, str) or not isinstance(salt, str):
        raise TypeError("token and salt must be str")
    payload = (salt + "\x00" + token).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def load_blocked_digests(
    lines: Iterable[str], salt: str
) -> Tuple[Set[str], List[int]]:
    """Parse blocked-token lines into digests.

    Each non-empty, non-comment line must be a single token. Malformed lines
    (multiple tokens, or empty after stripping) are reported by 1-based line
    number and never echoed.
    """

    digests: Set[str] = set()
    malformed: List[int] = []
    for line_number, raw in enumerate(lines, start=1):
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        tokens = _TOKEN_RE.findall(stripped)
        if len(tokens) != 1 or tokens[0] != stripped:
            malformed.append(line_number)
            continue
        digests.add(digest_token(tokens[0], salt))
    return digests, malformed


def scan_lines(
    path: str,
    lines: Sequence[str],
    blocked_digests: Set[str],
    salt: str,
) -> List[GuardFinding]:
    """Scan text lines for tokens whose salted digest is blocked."""

    findings: List[GuardFinding] = []
    for line_number, line in enumerate(lines, start=1):
        for token in _TOKEN_RE.findall(line):
            digest = digest_token(token, salt)
            if digest in blocked_digests:
                findings.append(
                    GuardFinding(path=path, line_number=line_number, digest=digest)
                )
    return findings


def scan_text(
    path: str,
    text: str,
    blocked_digests: Set[str],
    salt: str,
) -> List[GuardFinding]:
    """Convenience wrapper around scan_lines for a whole text blob."""

    return scan_lines(path, text.splitlines(), blocked_digests, salt)
