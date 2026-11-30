# ADR-001: Blind SHA-256 anonymisation registry and leak guard

## Status
Accepted

## Context
The production system must carry all 86 ontological entities as opaque
identifiers (`ENT-001`..`ENT-086`) with slots `SLOT-00`..`SLOT-12`. Real names
must never appear in code, prompts, logs or context. Asserting this is not
enough: the guarantee must be demonstrable by an automated, falsifiable check.

## Decision
1. A **registry** maps opaque identifiers to salted SHA-256 digests of the real
tokens. The registry stores digests only; plaintext never enters the repository.
2. A **leak guard** (`scripts/entity_leak_guard.py`) scans candidate text files,
   computes `sha256(salt + token)` for each whitespace-delimited token, and
   compares against the digest set.
3. The guard's report contains only `path:line` and a fixed message. The blocked
   value is never printed, so the guard cannot itself become a leak channel.
4. Exit codes are deterministic: `0` clean, `1` leak, `2` usage/config error,
   `3` malformed blocklist. The local runner (`scripts/verify.sh`) maps these to
   an abort-before-commit outcome.

## Consequences
- The zero-leak guarantee is verified by tests at three levels: unit (pure
  hashing/matching/exit-code logic), integration (registry + audit on a fixture
  branch), and end-to-end (operator runs the verification runner).
- Rotating the salt invalidates the blocklist; the salt is therefore versioned
  in its name (`eneik-anonymisation-v1`).
- The guard is a blind matcher: it cannot recover plaintext, only confirm a
  match. This is intentional and is the property the tests falsify against.
