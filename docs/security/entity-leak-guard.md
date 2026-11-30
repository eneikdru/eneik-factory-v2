# Entity Leak Guard

The entity leak guard (`scripts/entity_leak_guard.py`) scans a change for
blocked hash tokens listed in `docs/factory-2.0/blocked_hashes.json`.

## Blocking gate wiring

The guard is a hard blocking gate on two paths:

- CI: `.github/workflows/ci.yml` runs `python3 scripts/audit_pr.py` before the
  build. A non-zero exit aborts the workflow before any PR can be opened.
- Local: `python3 scripts/local_verification_runner.py` delegates to the same
  audit gate, so the local exit code and the referenced report path are
  identical to the CI path.

## Fail-closed contract

| Condition | Exit code |
| --- | --- |
| Guard passes | 0 |
| Blocked token detected | 1 |
| Guard missing, not executable, or unexpected exit code | 2 |

The guard report is written to `reports/entity_leak_guard.json`. Both runners
print that path on failure so the report can be inspected directly.

## Verification

```
python3 scripts/local_verification_runner.py
```
