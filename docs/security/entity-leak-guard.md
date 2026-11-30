# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context.
The guard is *blind*: it stores only salted SHA-256 digests of blocked names,
so the guard itself cannot become the leak.

## Usage

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python tools/entity_leak_guard.py src docs
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `scanned N artifact(s), 0 leaks`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> digest=<sha256>`. |
| 2 | Configuration or target error (missing salt, missing target, plaintext blocklist entry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python tools/hash_entity_name.py "Some Name"
```

Paste the resulting 64-character hex digest into
`tools/entity_leak_blocklist.json` under `digests`.

## Salt handling

The salt is a secret and is supplied via the `ENTITY_LEAK_GUARD_SALT`
environment variable (or `--salt`). It is never committed. Without a salt the
guard fails loudly with exit code 2 rather than silently passing.

## Verification

Run the falsification suite (no plaintext blocked name is ever written to
disk or printed by the tests):

```
python3 -m unittest scripts.test_entity_leak_guard -v
```

Expected result: all tests pass, including the injected-token detection
case (non-zero exit, hash-prefix-only report) and the clean-tree case
(zero exit with comparison counts).

```bash
python -m pytest tools/test_entity_leak_guard.py -q
```
