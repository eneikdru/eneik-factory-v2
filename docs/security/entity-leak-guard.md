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
| 2 | Configuration or registry error (missing registry, malformed entry, non-digest entry). |

## Self-test (falsification gate)

```bash
python3 scripts/entity_leak_guard.py --self-test
```

Builds a temporary registry containing the digest of a throwaway sentinel,
scans a temporary file containing that sentinel, and asserts the guard
detects it and reports only path, line and hash prefix. Exits 0 on PASS,
1 on FAIL. No real blocked name is involved and no plaintext is printed.

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The guard
rejects any entry that is not a 64-character hex digest, so a plaintext name
cannot be smuggled into the registry.

## Verification

```bash
python3 scripts/entity_leak_guard.py --self-test
python3 scripts/entity_leak_guard.py --root .
```
