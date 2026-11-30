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

Flags:

| Flag | Meaning |
|------|---------|
| `--root PATH` | Directory to scan recursively (default: current directory). |
| `--registry PATH` | Blocked-hash registry JSON (default: `docs/factory-2.0/blocked_hashes.json`). |
| `--json` | Emit the report as JSON. |
| `--quiet` | Suppress the report; rely on the exit code only. |

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; report states how many files and hashes were compared. |
| 1 | At least one blocked digest matched; report lists `LEAK <path>:<line> hash_prefix=<12 hex>`. |
| 2 | Configuration error (missing or malformed registry, plaintext entry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The guard
rejects any entry that is not a 64-character hex digest, so a plaintext name
cannot be smuggled into the registry.

## Salt handling

The guard is unsalted by design: it compares raw SHA-256 digests of candidate
tokens. The registry therefore holds digests only, and the guard never needs a
secret to run in CI. If a salted variant is ever required, it must be added as
a new flag with a matching registry format change, not by silently changing the
digest definition.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```
