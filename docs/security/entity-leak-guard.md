# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context.
The guard is *blind*: it stores only salted SHA-256 digests of blocked names,
so the guard itself cannot become the leak.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `compared N hashes across M files against K blocked hashes` and `result: CLEAN`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration error (missing registry, malformed registry, plaintext entry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 scripts/hash_entity_name.py "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`.

## Registry integrity

The registry accepts only 64-character lowercase hex digests. Any other entry
is rejected with exit code 2, so a plaintext name cannot be smuggled into the
registry and the guard cannot become the leak.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```
