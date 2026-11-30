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
| `--json` | Emit the report as JSON instead of the human-readable form. |
| `--quiet` | Suppress the report; rely on the exit code only. |

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; prints `compared N hashes across M files against K blocked hashes` and `result: CLEAN`. |
| 1 | At least one blocked digest matched; prints `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration error: registry missing, unreadable, or containing an entry that is not a 64-character hex digest. |

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode("utf-8")).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into the `blocked_hashes` array
of `docs/factory-2.0/blocked_hashes.json`. The guard refuses to load a
registry containing anything that is not a 64-character hex digest, so a
plaintext name cannot be smuggled in by accident.

## Blindness guarantees

The guard holds no plaintext blocked name at any point:

* the registry contains SHA-256 digests only;
* the report carries file path, 1-based line number and a 12-character hash
  prefix, nothing else;
* the JSON report exposes exactly the keys `path`, `line`, `hash_prefix` per
  match, plus aggregate counts.

## Coverage

One implementation covers every surface. A single recursive walk with a
shared extension filter scans code, prompts, logs and context bundles
(`.py`, `.java`, `.js`, `.ts`, `.svelte`, `.sql`, `.yaml`, `.json`, `.jsonl`,
`.md`, `.log`, `.prompt`, `.tmpl`, `.j2`, and more). VCS internals,
dependency caches, build output and the orchestrator's own bookkeeping
directory are skipped.

## Verification

```bash
python3 -m pytest tests/test_entity_leak_guard.py -q
```
