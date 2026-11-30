# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: the registry stores only SHA-256 hex digests of
blocked names, so the guard itself cannot become the leak.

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
| `--json` | Emit the report as JSON instead of the human-readable form. |
| `--quiet` | Suppress the report; rely on the exit code only. |

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; report states how many hashes were compared across how many files. |
| 1 | At least one blocked digest matched; report lists `LEAK <path>:<line> hash_prefix=<12 hex>`. |
| 2 | Configuration error (missing registry, malformed registry, plaintext entry). |

## Report shape

A match is reported as exactly three fields: file path, line number, and the
first 12 hex characters of the matched digest. The plaintext blocked name is
never stored, printed, or logged by the guard.

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character lowercase hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The loader
rejects any entry that is not a 64-character hex digest, so a plaintext name
cannot be smuggled into the registry.

## Coverage

A single recursive walk with one shared extension filter covers every surface:
source code, prompts, logs, and context bundles. There is no per-surface copy
of the scanner.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```
