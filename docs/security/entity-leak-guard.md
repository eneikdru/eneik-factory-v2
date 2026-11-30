# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context.
The guard is *blind*: it stores only salted SHA-256 digests of blocked names,
so the guard itself cannot become the leak.

## Usage

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `compared N hashes across M files against K blocked hashes` and `result: CLEAN`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> hash_prefix=<12 hex>`. |
| 2 | Configuration or target error (missing salt, missing registry, missing scan target, plaintext blocklist entry). |

The guard never prints a plaintext blocked name: report lines carry only the
file path, line number, and a 12-character hash prefix.

## Adding a blocked name

Never commit the plaintext. Hash it locally with the shared salt and append
the digest:

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 -c 'import hashlib, os, sys; \
print(hashlib.sha256((os.environ["ENTITY_LEAK_GUARD_SALT"] + sys.argv[1]).encode()).hexdigest())' \
  "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The guard
rejects any entry that is not a 64-character hex digest, so a plaintext name
can never be smuggled into the registry.

## Salt handling

The salt is a secret and is supplied via the `ENTITY_LEAK_GUARD_SALT`
environment variable (or `--salt`). It is never committed. Without a salt the
guard fails loudly with exit code 2 rather than silently passing.

## Verification

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 scripts/entity_leak_guard.py --root .
```

A clean tree exits 0 and prints the scanned-artifact summary. A tree
containing a blocked token exits 1 and reports the file and line. A missing
scan target exits 2 with a loud error.
