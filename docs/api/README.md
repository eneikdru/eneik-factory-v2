# Effective Weights Read API — Contract Notes

This directory holds the shared, machine-readable API contract for the effective
weights read model. The contract is authored for BARCAN-TAG-12 and is consumed
by BARCAN-TAG-02 (backend) and BARCAN-TAG-11 (frontend) in parallel.

## Files

- `weights.openapi.yaml` — OpenAPI 3.1 specification for `GET /v1/weights`.

## Grounding

The contract is grounded in the current domain model described in the project
brief:

- Entities are anonymized as `ENT-001`..`ENT-086` and slots as `SLOT-00`..`SLOT-12`.
  No field in the contract exposes a real entity name.
- Three weight tiers:
  - `T1` (classical floor): base `1.0`, max `1.5`
  - `T2` (transitional): base `2.5`, max `4.0`
  - `T3` (modern): base `5.0`, max `8.0`
- `effective_weight` is the value after an optional multiplier is applied and
  clamped to the tier's `max_weight`.

## Error cases

| Code | Status | When |
| --- | --- | --- |
| `unknown_tier` | 400 | `tier` is not one of `T1`, `T2`, `T3` |
| `invalid_multiplier` | 400 | `multiplier` is not a finite number in `(0, 10]` |
| `datastore_unavailable` | 503 | The weight datastore cannot be reached |

## Versioning policy

This contract is versioned by URL path (`/v1`). Any breaking change — removing a
field, changing a field type, changing an enum value, or changing the status code
for an existing error case — MUST be published under a new versioned path
(`/v2`) rather than edited in place. Additive, backward-compatible changes may
extend `/v1`.

## Stub compatibility

Both backend and frontend may build against a mock that returns the shapes in
`weights.openapi.yaml` before the real datastore is wired. The mock must honor
the same error codes and status codes listed above.

## Verification

Validate the OpenAPI document with any OpenAPI 3.1 validator, for example:

```sh
npx @redocly/cli lint docs/api/weights.openapi.yaml
```

Expected result: no errors (warnings about missing examples are acceptable).
