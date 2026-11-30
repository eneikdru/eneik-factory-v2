# Entity Leak Guard

The entity leak guard is a blind SHA-256 scanner. It detects blocked entity
names in scanned artefacts without ever holding or printing a plaintext name.

## How it stays blind

- The registry (`docs/factory-2.0/blocked_hashes.json`) stores SHA-256 digests
  only. If a non-digest entry is present, the guard refuses to run (exit 2)
rather than risk carrying plaintext.
- Candidate tokens are hashed in memory and compared against the digest set.
  The plaintext token is never stored, logged or echoed.
- A match is reported as `path:line: sha256:<12-hex-prefix>`. The prefix is a
  truncated digest, not a name.
- The guard's own source and the digest registry are excluded from the scan so
  that digest material is not reported as a leak.

## Surfaces covered

A single scan implementation walks every surface; there is no per-surface copy
of the matching logic:

- `src` (application code)
- `scripts` (tooling and prompts)
- `docs` (documentation and context bundles)
- `frontend/src` (browser code)
- `src/main/resources` (runtime resources and logs)

## Exit codes

| Code | Meaning |
|------|---------|
| 0 | Clean tree; report states files and hashes compared |
| 1 | At least one blocked digest matched |
| 2 | Configuration or usage error |

## Verification

```
python3 scripts/entity_leak_guard.py
```

On a clean tree the guard prints, for example:

```
entity_leak_guard: clean - 412 file(s) compared against 7 hash(es)
```

To prove detection, inject a token whose digest is in the registry into a
scratch file under a scanned surface, run the guard, and confirm it exits
non-zero and prints only the path, line and digest prefix.
