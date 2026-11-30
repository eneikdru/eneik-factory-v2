# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context.
The guard is *blind*: it stores only salted SHA-256 digests of blocked names,
so the guard itself cannot become the leak.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root . \
  --registry docs/factory-2.0/blocked_hashes.json
```

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `compared N hashes across M files against K blocked hashes` and `result: CLEAN`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration error (missing or malformed registry, plaintext entry in the registry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The guard
rejects any entry that is not a 64-character lowercase hex digest, so a
plaintext name cannot be smuggled into the registry.

## Salt handling

The guard is blind by construction: it hashes candidate tokens from scanned
files and compares them against the digest registry. No salt is required for
the current threat model (the registry is a set of digests, not a password
store). If a salt is introduced later it must be supplied via an environment
variable and never committed.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```
