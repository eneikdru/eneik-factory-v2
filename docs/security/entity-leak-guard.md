# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context.
The guard scans repository artifacts for blocked names while storing **only
salted SHA-256 digests** of those names. The guard therefore cannot become the
leak it is meant to prevent.

## Components

| File | Role |
| --- | --- |
| `tools/entity_leak_guard.py` | Scanner. Reads a digest-only blocklist and reports `file:line` hits. |
| `tools/entity_leak_blocklist.txt` | Digest-only blocklist. No plaintext names. |
| `tools/entity_leak_digest.py` | Helper that prints digests for names supplied on argv/stdin. |
| `tools/test_entity_leak_guard.py` | Unit tests covering detection, clean runs, missing targets, and plaintext absence. |

## Usage

```bash
# Scan the repository (or any subset of paths).
python3 tools/entity_leak_guard.py .

# Regenerate digests for a name without writing plaintext to disk.
python3 tools/entity_leak_digest.py SomeEntityName >> tools/entity_leak_blocklist.txt
```

## Exit codes

| Code | Meaning |
| --- | --- |
| `0` | Clean scan. Prints `OK: scanned N artifact(s), no leaks detected`. |
| `1` | Leak(s) detected. Prints `LEAK <path>:<line> digest=<sha256>` per hit. |
| `2` | Configuration or usage error (missing target, malformed blocklist). |

A missing scan target is a hard error: the guard fails closed rather than
silently passing on a typo or an incomplete checkout.

## Salt

The digest salt is read from `$ENTITY_LEAK_GUARD_SALT`. A deterministic
fallback keeps local runs reproducible; production CI should set the variable
from the secret store so the blocklist cannot be brute-forced offline.

## Verification

```bash
python3 -m unittest tools/test_entity_leak_guard.py -v
```
