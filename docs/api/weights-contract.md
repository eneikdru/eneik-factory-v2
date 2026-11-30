# Effective Weights Read Contract

This note is the human-readable companion to
[`effective-weights.openapi.yaml`](./effective-weights.openapi.yaml). The
OpenAPI document is normative; this note only explains intent.

## Scope

Read-only contract for the effective-weight read model. It covers the
endpoints, request parameters, response shape and error cases that the
backend (BARCAN-TAG-02) and the operator UI (BARCAN-TAG-11) build against
in parallel.

## Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/v1/weights/tiers` | List the tier ladder (`T1`, `T2`, `T3`) with base and max weight. |
| `GET` | `/api/v1/weights/tiers/{tier}` | List effective weights for one tier. |

## Response shape

`GET /api/v1/weights/tiers/{tier}` returns a JSON array. Every element is
an object with exactly these fields:

| Field | Type | Meaning |
| --- | --- | --- |
| `entityId` | string, `^ENT-[0-9]{3}$` | Coded entity identifier. |
| `slot` | string, `^SLOT-(0[0-9]\|1[0-2])$` | Ontology slot identifier. |
| `tier` | `T1` \| `T2` \| `T3` | Tier of the entity. |
| `baseWeight` | number | Base weight of the tier. |
| `maxWeight` | number | Hard ceiling of the tier. |
| `effectiveWeight` | number | Base weight times multiplier, clamped to `maxWeight`. |

No field requires knowledge of a real entity name. Consumers must treat
`entityId` and `slot` as opaque coded identifiers.

## Error cases

| Status | Code | When |
| --- | --- | --- |
| `404` | `UNKNOWN_TIER` | The path tier is not one of `T1`, `T2`, `T3`. |
| `400` | `INVALID_MULTIPLIER` | `multiplier` is present but not a finite number in `(0, 10]`. |
| `503` | `DATASTORE_UNAVAILABLE` | The weight read model cannot be served. |

All error bodies use the `ErrorResponse` shape: `{ "code": string, "message": string }`.

## Versioning

Breaking changes require a new versioned path (for example
`/api/v2/weights/tiers/{tier}`). In-place edits of an existing path are
not permitted; additive, backward-compatible fields may be introduced on
the current version.

## Verification

The contract is checked statically, without a build tool:

```
python3 -c "import sys,yaml; d=yaml.safe_load(open('docs/api/effective-weights.openapi.yaml')); assert d['openapi'].startswith('3.'); assert '/api/v1/weights/tiers/{tier}' in d['paths']; s=d['components']['schemas']['EffectiveWeightView']; assert set(s['required'])=={'entityId','slot','tier','baseWeight','maxWeight','effectiveWeight'}; print('contract ok')"
```

Expected result: `contract ok`.
