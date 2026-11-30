# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: the registry stores only SHA-256 hex digests of
blocked names, so the guard itself cannot become the leak. The guard never
holds, prints or logs a plaintext blocked name.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root . \
  --registry docs/factory-2.0/blocked_hashes.json
```

Options:

| Flag | Meaning |
|------|---------|
| `--root PATH` | Directory to scan recursively (default: current directory). |
| `--registry PATH` | Blocked-hash registry JSON (default: `docs/factory-2.0/blocked_hashes.json`). |
| `--json` | Emit the report as JSON instead of text. |
| `--quiet` | Suppress the report; rely on the exit code only. |

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; the report states how many hashes were compared across how many files. |
| 1 | At least one blocked digest matched; each hit is reported as `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration error: registry missing, unreadable, or containing an entry that is not a 64-character hex digest. |

## What is scanned

One implementation covers every surface. A single recursive walk with a shared
extension filter covers source code, prompts, logs, context bundles, SQL,
configuration, documentation and shell scripts. Binary files, files larger than
8 MiB, symlinks, VCS internals, dependency caches, build output and the
orchestrator's own bookkeeping directory are skipped.

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character lowercase hex digest into
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`. The loader
rejects any entry that is not a 64-character hex digest, so a plaintext name
cannot be smuggled into the registry by accident.

## Verification

```bash
python3 -m unittest scripts/test_entity_leak_guard.py -v
```

The suite proves the security property by falsification: it injects a
synthetic token, hashes it into a temporary registry, and asserts that the
guard exits non-zero while its stdout, stderr and JSON report contain only the
file path, line number and hash prefix.
