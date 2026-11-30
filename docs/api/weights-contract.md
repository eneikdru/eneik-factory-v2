# Effective Weights Read Contract

The machine-readable contract is [`effective-weights.openapi.yaml`](./effective-weights.openapi.yaml).
This document is the human-readable companion; where the two disagree, the
OpenAPI file is authoritative.

## Endpoint

`GET /api/v1/weights/tiers/{tier}`

Path parameter `tier` is one of `T1`, `T2`, `T3`. Optional query parameter
`multiplier` is a finite number greater than 0 (default `1.0`).

## Response shape

A JSON array of objects, each carrying:

| Field | Type | Meaning |
|-------|------|---------|
| `entityId` | string | Coded entity id, `ENT-001`..`ENT-086` |
| `slot` | string | Ontology slot, `SLOT-00`..`SLOT-12` |
| `tier` | string | `T1`, `T2`, or `T3` |
| `baseWeight` | number | Tier base weight (T1 1.0, T2 2.5, T3 5.0) |
| `maxWeight` | number | Tier ceiling (T1 1.5, T2 4.0, T3 8.0) |
| `effectiveWeight` | number | Calibrated weight, clamped to `[baseWeight, maxWeight]` |

Array ordering is not part of the contract; consumers must not depend on it.

## Error cases

| Status | Code | When |
|--------|------|------|
| 400 | `INVALID_MULTIPLIER` | `multiplier` is non-numeric, zero, negative, NaN or infinite |
| 404 | `UNKNOWN_TIER` | `tier` is not one of `T1`, `T2`, `T3` |
| 503 | `DATASTORE_UNAVAILABLE` | The weight datastore cannot be reached |

Error bodies are `{ "code": string, "message": string }`.

## Versioning rule

`/api/v1/...` is frozen. Any breaking change (removed field, changed type,
changed semantics, new required field) MUST be published under a new versioned
path such as `/api/v2/...`. In-place edits to `/api/v1/...` are not permitted.

## Anonymity invariant

No field in this contract requires knowledge of a real entity name. All entity
references are coded identifiers and slots, consistent with the ontology
anonymisation invariant.
