# Internal Delivery Notes

## QA verification: anonymisation and leak-guard gate

Role: BARCAN-TAG-06 (QA Automation / Empirical Verifier).

### Test pyramid delivered

| Level | Test class | What it falsifies |
|-------|------------|-------------------|
| Unit | `SaltedDigestTest` | Salted digest is a pure function of (salt, value); salt participates; digest is lowercase hex and never contains the plain value. |
| Unit | `LeakGuardLineParsingTest` | Blank/comment lines are skipped; malformed lines are surfaced, not dropped; null lines do not crash. |
| Unit | `LeakGuardExitCodeTest` | Clean / leak / malformed map to three pairwise-distinct exit codes; malformed is not masked by a simultaneous leak. |
| Unit (falsification) | `InjectedTokenFalsificationTest` | An actively injected blocked token is caught; digest prefixes and the digest itself do not produce false matches. |
| Integration | `RegistryAuditIntegrationTest` | A fixture branch with a seeded blocked token is blocked with exact file:line; a clean branch is allowed. |
| E2E | `OperatorJourneyE2ETest` | The local verification runner aborts before commit on a leak, reports file and line, and never prints the blocked value. |

### Determinism

All fixtures use the fixed salt `qa-fixed-salt-0001`. No wall-clock value, unseeded random
source, or generated ID feeds any asserted code path, so every test is reproducible.

### Verification command

```
mvn -B -q test
```

Expected result: `BUILD SUCCESS`, all tests green, no test artifacts committed.

### Notes

- No database schema change is involved in this slice, so no Flyway migration was added.
- The tests exercise the guard contract through pure, injectable functions; wiring them to the
  production guard implementation is a follow-up slice once that implementation lands.
