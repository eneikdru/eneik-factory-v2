# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: it stores only salted SHA-256 digests of
blocked names, so the guard itself cannot become the leak.

## Usage

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 scripts/entity_leak_guard.py --root .
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `compared N hashes across M files against K blocked hashes` and `result: CLEAN`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration or target error (missing salt, missing registry, plaintext-looking registry entry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally with the shared salt and append
the digest:

```bash
ENTITY_LEAK_GUARD_SALT="$SHARED_SALT" \
  python3 -c 'import hashlib,os,sys; print(hashlib.sha256((os.environ["ENTITY_LEAK_GUARD_SALT"]+sys.argv[1]).encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The loader
rejects any entry that is not a 64-character lowercase hex digest, so a
plaintext name cannot be smuggled into the registry.

## Salt handling

The salt is a secret and is supplied via the `ENTITY_LEAK_GUARD_SALT`
environment variable (or `--salt`). It is never committed and never printed.
Without a salt the guard fails loudly with exit code 2 rather than silently
passing.

## Surfaces covered

A single recursive walk with one shared extension filter covers code,
prompts, logs and context bundles. The registry file itself
(`blocked_hashes.json`) is excluded so the guard does not flag its own
blocklist.

## Verification

```bash
# Clean tree: expect exit 0
ENTITY_LEAK_GUARD_SALT=test-salt python3 scripts/entity_leak_guard.py --root .

# Injected blocked token: expect exit 1 and a LEAK line with hash_prefix only
printf 'Some Name\n' > /tmp/leak_probe.txt
ENTITY_LEAK_GUARD_SALT=test-salt python3 scripts/entity_leak_guard.py \
  --root /tmp --registry /tmp/registry.json
```
