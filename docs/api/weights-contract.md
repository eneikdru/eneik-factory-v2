# Effective Weights Read Contract (v1)

Machine-readable source of truth: [`weights.openapi.yaml`](./weights.openapi.yaml).
This note is a reading aid only; where the two disagree, the OpenAPI file wins.

## Scope

Read-only contract for effective weight read models. It fixes the shape that
backend and frontend build against in parallel. It does not describe write
paths, calibration jobs, or the shadow A/B harness.

## Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/api/v1/weights?tier={T1\|T2\|T3}&multiplier={n}` | List effective weights for a tier |
| GET | `/api/v1/weights/{entityId}?multiplier={n}` | Read one coded entity |

## Response shape

`GET /api/v1/weights` returns:

```json
{
  "tier": "T3",
  "multiplier": 1.0,
  "items": [
    {
      "entityId": "ENT-001",
      "slot": "SLOT-00",
      "tier": "T3",
      "baseWeight": 5.0,
      "maxWeight": 8.0,
      "effectiveWeight": 5.0
    }
  ]
}
```

Every item carries exactly the six fields required by the acceptance criteria:
coded entity id, slot, tier, base weight, max weight, effective weight.

## Tier constants

| Tier | baseWeight | maxWeight |
| --- | --- | --- |
| T1 | 1.0 | 1.5 |
| T2 | 2.5 | 4.0 |
| T3 | 5.0 | 8.0 |

`effectiveWeight` is always in `[0.0, maxWeight]`.

## Error cases

| Status | code | When |
| --- | --- | --- |
| 400 | `UNKNOWN_TIER` | `tier` is missing or not one of `T1`, `T2`, `T3` |
| 400 | `INVALID_MULTIPLIER` | `multiplier` is non-numeric, non-finite, or outside `[0.0, 10.0]` |
| 404 | `UNKNOWN_ENTITY` | `entityId` does not match a known coded entity |
| 503 | `DATASTORE_UNAVAILABLE` | The backing store is unreachable or timed out |

All error bodies use the same `ErrorResponse` shape: `{ "code", "message" }`.

## Versioning

Any breaking change (removed field, changed type, changed semantics, changed
status code for an existing case) must be published under a new versioned path
prefix, e.g. `/api/v2/weights`. Editing a released version in place is
forbidden. Additive, optional fields may be introduced within `v1`.

## Anonymity invariant

No field in this contract carries or requires a real entity name. Identifiers
are coded: `ENT-001..ENT-086` and `SLOT-00..SLOT-12`. Consumers must not infer
or reconstruct real names from these identifiers.
