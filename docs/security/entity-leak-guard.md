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
| 0 | Clean scan; prints `scanned N artifact(s), 0 leaks`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> digest=<sha256>`. |
| 2 | Configuration or target error (missing salt, missing/nonexistent scan target, plaintext blocklist entry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 -c 'import hashlib,os,sys; print(hashlib.sha256((os.environ["ENTITY_LEAK_GUARD_SALT"]+sys.argv[1]).encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`.

## Salt handling

The salt is a secret and is supplied via the `ENTITY_LEAK_GUARD_SALT`
environment variable (or `--salt`). It is never committed. Without a salt the
guard fails loudly with exit code 2 rather than silently passing.

## Verification

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 scripts/entity_leak_guard.py --root .
```

Expected on a clean tree: exit code 0 and a `compared N hashes across M files
against K blocked hashes` summary line. A missing salt or a nonexistent
`--root` exits 2; any digest match exits 1 and prints `LEAK <path>:<line>
hash_prefix=<12 hex chars>`.
