# Blind SHA-256 Entity Leak Guard

## Purpose

Prevent real entity names from leaking into code, prompts, logs, or context
bundles. The guard is *blind*: the registry stores only SHA-256 hex digests of
blocked names, so the guard itself can never become the leak.

## Usage

```bash
python3 scripts/entity_leak_guard.py --root .
```

Optional flags:

| Flag | Meaning |
|------|---------|
| `--root PATH` | Directory to scan recursively (default: current directory). |
| `--registry PATH` | Blocked-hash registry (default: `docs/factory-2.0/blocked_hashes.json`). |
| `--json` | Emit the report as JSON. |
| `--quiet` | Suppress the report; rely on the exit code only. |

Exit codes:

| Code | Meaning |
|------|---------|
| 0 | Clean scan; report states how many hashes were compared across how many files. |
| 1 | At least one blocked digest matched; each hit prints `LEAK <path>:<line> hash_prefix=<12 hex chars>`. |
| 2 | Configuration error (missing registry, malformed JSON, or a registry entry that is not a 64-character hex digest). |

## Report blindness

Every report line carries exactly three facts: file path, line number and a
12-character hash prefix. No plaintext blocked name is ever stored, printed or
logged by the guard, and the registry loader refuses any entry that is not a
SHA-256 hex digest so a plaintext name cannot be smuggled in.

## Adding a blocked name

Never commit the plaintext. Hash it locally and append the digest:

```bash
python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "Some Name"
```

Paste the resulting 64-character hex digest into the `blocked_hashes` array of
`docs/factory-2.0/blocked_hashes.json`.

## Coverage

One implementation covers every surface. The guard walks the tree once and
applies a single shared extension/basename filter, so code, prompts, logs and
context bundles are all scanned by the same code path rather than by a copy per
surface. VCS internals, dependency caches, build output and the orchestrator's
bookkeeping directory are skipped.

## CI gate

The guard runs as a blocking job in `.github/workflows/ci.yml`
(`entity-leak-guard`): it first runs its own falsification tests, then scans the
repository. A non-zero exit fails the pull request.

## Verification

```bash
python3 -m unittest discover -s scripts -p 'test_entity_leak_guard.py' -v
python3 scripts/entity_leak_guard.py --root .
```
