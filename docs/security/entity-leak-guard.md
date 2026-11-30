# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: the registry holds only SHA-256 hex digests of
blocked names, so the guard itself can never become the leak. It never stores,
prints or logs a plaintext blocked name.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Options:

| Flag | Meaning |
|------|---------|
| `--root PATH` | Directory to scan recursively (default: current directory). |
| `--registry PATH` | Blocked-hash registry JSON (default: `docs/factory-2.0/blocked_hashes.json`). |
| `--json` | Emit the report as JSON instead of the human-readable form. |
| `--quiet` | Suppress the report; rely on the exit code only. |

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; the report states how many hashes were compared across how many files. |
| 1 | At least one blocked digest matched; each hit is reported as `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration error (registry missing, unreadable, or containing a non-digest entry). |

## Surfaces covered

A single recursive walk with one shared extension filter covers code, prompts,
logs and context bundles. There is no per-surface copy of the scanner. Binary
extensions, VCS internals, dependency caches, build output and the
orchestrator's own bookkeeping directory are skipped.

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest to
`docs/factory-2.0/blocked_hashes.json` under `blocked_hashes`:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

The registry loader rejects any entry that is not a 64-character lowercase hex
digest, so a plaintext name cannot be smuggled in by mistake.

## Verification

```bash
python3 -m pytest scripts/test_entity_leak_guard.py -q
```

The suite proves, using synthetic tokens only:

* an injected blocked token makes the guard exit non-zero and report only the
  file path, line number and hash prefix;
* a clean tree exits zero and reports the number of files and hashes compared;
* the guard's source, stdout and stderr never contain a plaintext blocked name;
* code, prompts, logs and context bundles are all covered by the same
  implementation;
* a missing or malformed registry fails loudly with exit code 2 rather than
  silently passing.
