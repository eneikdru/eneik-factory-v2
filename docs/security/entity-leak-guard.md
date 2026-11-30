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
| 0 | Clean scan; prints `compared N hashes across M files against K blocked hashes` and `result: CLEAN`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> hash_prefix=<12 hex>`. |
| 2 | Configuration error (missing registry, malformed JSON, or a non-digest entry). |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append only the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode("utf-8")).hexdigest())' "Some Name"
```

Paste the resulting 64-character lowercase hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The guard
rejects any entry that is not a 64-character hex digest, so a plaintext name
cannot be smuggled into the registry.

## Blindness guarantees

- The registry holds only SHA-256 hex digests; no plaintext name is stored.
- Report output is limited to file path, line number and a 12-character hash
  prefix.
- The guard's own source, stdout and stderr never contain a plaintext blocked
  name.
- A single recursive walk with one shared extension filter covers code,
  prompts, logs and context bundles; there is no per-surface copy.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```
