# Internal Delivery Notes

## Anonymisation leak guard

The anonymisation gate is enforced automatically at two points:

1. **CI (pre-PR audit)** - `.github/workflows/ci.yml` runs
   `scripts/entity_leak_guard.py` as a blocking stage before `mvn verify`.
   A blocked token fails the job, so no pull request is created.
2. **Local verification** - `scripts/verify.sh` runs the same guard as a
   mandatory stage. A guard failure aborts the run with a non-zero exit code.

### Verification command

```bash
bash scripts/verify.sh
```

On success the guard result is recorded in `build/leak-guard.log` together with
`scanned_artifacts=<N>`.

### Disabling the guard

Setting `ENEIK_LEAK_GUARD_ENABLED=false` skips the guard, but both CI and the
local runner emit an explicit warning that anonymisation is **UNENFORCED**.
This is intended only for incident triage, never for normal operation.
