"""Pure hashing and matching logic for the entity leak guard.

Design constraints (BARCAN-TAG-06):

* The blocked value itself is never stored, compared in clear text, or
  printed. Only salted SHA-256 digests are compared.
* The salt is injectable so tests are deterministic and reproducible.
* Malformed registry lines are reported as findings, never silently skipped
  (a silently skipped line is a guard that is unreachable from its defect).
* Exit codes are a total, explicit mapping: 0 clean, 1 leak, 2 usage error.
"""

from __future__ import annotations

import hashlib
import os
from dataclasses import dataclass, field
from typing import Iterable, Iterator, List, Optional, Sequence, Tuple

EXIT_CLEAN = 0
EXIT_LEAK = 1
EXIT_USAGE = 2

DEFAULT_SALT_ENV = "ENEIK_LEAK_GUARD_SALT"
DEFAULT_SALT = "eneik-leak-guard-default-salt"

# Minimum token length considered for matching. Shorter tokens produce
# pathological false positives on ordinary prose and are rejected as
# malformed registry entries instead of being matched.
MIN_TOKEN_LENGTH = 4


def digest_token(token: str, salt: str) -> str:
    """Return the hex salted SHA-256 digest of ``token``.

    The digest is the only representation of the blocked value that ever
    leaves this function.
    """
    if not isinstance(token, str):
        raise TypeError("token must be a str")
    if not isinstance(salt, str):
        raise TypeError("salt must be a str")
    payload = (salt + "\x00" + token).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


@dataclass(frozen=True)
class GuardConfig:
    """Injectable configuration for :class:`LeakGuard`."""

    salt: str = DEFAULT_SALT
    min_token_length: int = MIN_TOKEN_LENGTH

    @classmethod
    def from_env(cls, env: Optional[dict] = None) -> "GuardConfig":
        source = os.environ if env is None else env
        return cls(salt=source.get(DEFAULT_SALT_ENV, DEFAULT_SALT))


@dataclass(frozen=True)
class GuardFinding:
    """A single guard finding. Never carries the blocked value."""

    path: str
    line_number: int
    entity_id: str
    reason: str

    def render(self) -> str:
        return "{path}:{line}: {reason} ({entity_id})".format(
            path=self.path,
            line=self.line_number,
            reason=self.reason,
            entity_id=self.entity_id,
        )


@dataclass
class GuardResult:
    """Aggregate result of a guard run."""

    findings: List[GuardFinding] = field(default_factory=list)
    scanned_files: int = 0
    scanned_lines: int = 0

    @property
    def blocked(self) -> bool:
        return bool(self.findings)

    @property
    def exit_code(self) -> int:
        return EXIT_LEAK if self.blocked else EXIT_CLEAN

    def render(self) -> str:
        if not self.blocked:
            return "leak-guard: clean ({files} files, {lines} lines)".format(
                files=self.scanned_files, lines=self.scanned_lines
            )
        header = "leak-guard: BLOCKED ({count} finding(s))".format(
            count=len(self.findings)
        )
        return "\n".join([header] + [f.render() for f in self.findings])


class MalformedRegistryLine(ValueError):
    """Raised when a registry line cannot be parsed."""


def parse_blocked_line(line: str) -> Tuple[str, str]:
    """Parse one ``ENTITY_ID<TAB>SHA256_DIGEST`` registry line.

    Returns ``(entity_id, digest)``. Raises :class:`MalformedRegistryLine`
    for blank lines, missing separators, unknown entity ids, or digests that
    are not 64 lowercase hex characters.
    """
    stripped = line.strip()
    if not stripped or stripped.startswith("#"):
        raise MalformedRegistryLine("blank or comment line")
    if "\t" not in stripped:
        raise MalformedRegistryLine("missing tab separator")
    entity_id, digest = stripped.split("\t", 1)
    entity_id = entity_id.strip()
    digest = digest.strip()
    if not entity_id.startswith("ENT-") or len(entity_id) != 7:
        raise MalformedRegistryLine("entity id is not ENT-NNN")
    if len(digest) != 64 or any(c not in "0123456789abcdef" for c in digest):
        raise MalformedRegistryLine("digest is not 64 lowercase hex chars")
    return entity_id, digest


def load_blocked_digests(
    lines: Iterable[str],
) -> Tuple[dict, List[GuardFinding]]:
    """Load ``digest -> entity_id`` from registry lines.

    Malformed lines are returned as findings against the registry path
    ``<registry>`` so the caller can fail closed instead of ignoring them.
    """
    digests: dict = {}
    findings: List[GuardFinding] = []
    for index, line in enumerate(lines, start=1):
        try:
            entity_id, digest = parse_blocked_line(line)
        except MalformedRegistryLine as exc:
            findings.append(
                GuardFinding(
                    path="<registry>",
                    line_number=index,
                    entity_id="ENT-???",
                    reason="malformed registry line: {0}".format(exc),
                )
            )
            continue
        digests[digest] = entity_id
    return digests, findings


def _iter_candidate_tokens(line: str, min_length: int) -> Iterator[str]:
    """Yield candidate tokens from a line.

    Splits on whitespace and common punctuation so that a blocked value
    embedded in prose, a quoted string, or a JSON blob is still found.
    """
    separators = " \t\r\n\"'`,;:()[]{}=<>|/\\!?*&^%$#@~+"
    token = []
    for char in line:
        if char in separators:
            if token:
                candidate = "".join(token)
                if len(candidate) >= min_length:
                    yield candidate
                token = []
        else:
            token.append(char)
    if token:
        candidate = "".join(token)
        if len(candidate) >= min_length:
            yield candidate


class LeakGuard:
    """Salted-digest leak guard over a set of files."""

    def __init__(
        self,
        blocked_digests: dict,
        config: Optional[GuardConfig] = None,
    ) -> None:
        self._blocked = dict(blocked_digests)
        self._config = config or GuardConfig()

    @property
    def config(self) -> GuardConfig:
        return self._config

    def scan_line(self, path: str, line_number: int, line: str) -> List[GuardFinding]:
        findings: List[GuardFinding] = []
        for candidate in _iter_candidate_tokens(line, self._config.min_token_length):
            digest = digest_token(candidate, self._config.salt)
            entity_id = self._blocked.get(digest)
            if entity_id is not None:
                findings.append(
                    GuardFinding(
                        path=path,
                        line_number=line_number,
                        entity_id=entity_id,
                        reason="blocked entity token",
                    )
                )
        return findings

    def scan_text(self, path: str, text: str) -> List[GuardFinding]:
        findings: List[GuardFinding] = []
        for index, line in enumerate(text.splitlines(), start=1):
            findings.extend(self.scan_line(path, index, line))
        return findings

    def scan_files(self, paths: Sequence[str]) -> GuardResult:
        result = GuardResult()
        for path in paths:
            with open(path, "r", encoding="utf-8", errors="replace") as handle:
                text = handle.read()
            result.scanned_files += 1
            result.scanned_lines += len(text.splitlines())
            result.findings.extend(self.scan_text(path, text))
        return result
