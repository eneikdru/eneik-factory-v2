# Entity Leak Guard

The entity leak guard (`scripts/entity_leak_guard.py`) is the anonymisation
control for Factory 2.0. All 86 ontological entities are coded as
`ENT-001..ENT-086`; real names must never appear in code, prompts, logs or
context. The guard compares artifacts against a blind SHA-256 blocklist
(`docs/factory-2.0/blocked_hashes.json`) and fails when a blocked token is
found.

## Enforcement points

| Point | Command | Behaviour on failure |
|-------|---------|----------------------|
| CI (pre-PR audit) | `python3 scripts/entity_leak_guard.py --root . --blocked docs/factory-2.0/blocked_hashes.json` | Job fails; the `build` job depends on it, so no pull request can be green. |
| Local verification | `./scripts/verify.sh` | Runner aborts with a non-zero exit code before the build stage. |

## Local verification runner

`scripts/verify.sh` runs the mandatory stages in order:

1. **entity leak guard** (blocking)
2. **maven build and test** (`mvn -B verify`)

On success the guard result is recorded in the run log together with the count
of scanned artifacts, for example:

```
[verify] entity leak guard PASSED - scanned artifacts: 142
```

## Disabling the guard

For local debugging only, the guard stage can be skipped:

```
ENEIK_LEAK_GUARD_ENABLED=false ./scripts/verify.sh
```

The runner then prints an explicit warning that anonymisation is unenforced.
This switch is never set in CI; the CI job always runs the guard.
