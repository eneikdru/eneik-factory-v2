# Entity Leak Guard

The entity leak guard (`scripts/entity_leak_guard.py`) is a blind SHA-256
scanner. It detects blocked entity names in repository artifacts without ever
storing or printing those names in plaintext.

## Why blind digests

The guard exists to prevent entity-name leakage. If the guard itself stored the
blocked names in plaintext, it would become the very leak it is meant to
prevent. Therefore the blocklist (`docs/factory-2.0/blocked_hashes.json`)
contains only salted SHA-256 digests.

## Digest format

```
sha256("eneik-entity-leak-guard-v1" + "\x00" + casefold(strip(token)))
```

The salt is a fixed, non-secret domain separator. It is not a credential and
must never be treated as one. Rotating it requires regenerating the blocklist.

## Usage

```bash
python3 scripts/entity_leak_guard.py .
python3 scripts/entity_leak_guard.py src docs --blocklist docs/factory-2.0/blocked_hashes.json
```

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Scan completed, no blocked tokens found |
| 1 | One or more blocked tokens found (file and line reported) |
| 2 | Scan target missing or blocklist unreadable (fails loudly) |

## Guarantees

- A missing scan target exits non-zero; the guard never silently passes.
- A hit report contains the file path, line number, and a truncated digest
  prefix only. The matched plaintext token is never printed.
- The guard's own source and blocklist contain no plaintext blocked names.
- A malformed blocklist entry is a hard failure, not a silent skip.
