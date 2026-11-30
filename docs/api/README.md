# API Contracts

This directory holds the machine-readable API contracts that backend and
frontend build against in parallel. A contract here is a specification, not an
implementation.

## Effective Weights Read API

- Contract: [`weights.openapi.yaml`](./weights.openapi.yaml) (OpenAPI 3.1.0)
- Versioned path prefix: `/v1`

### Endpoint

`GET /v1/weights?tier={T1|T2|T3}&multiplier={number}`

Returns a list of objects, each carrying:

| Field              | Type   | Meaning                                        |
|--------------------|--------|------------------------------------------------|
| `entity_id`        | string | Coded entity id, `ENT-001`..`ENT-086`          |
| `slot`             | string | Coded slot, `SLOT-00`..`SLOT-12`               |
| `tier`             | string | `T1`, `T2`, or `T3`                            |
| `base_weight`      | number | Tier base weight before multiplier/clamping    |
| `max_weight`       | number | Tier ceiling                                   |
| `effective_weight` | number | Final ranking value                            |

### Error cases

| Status | Code                    | When                                              |
|--------|-------------------------|---------------------------------------------------|
| 404    | `UNKNOWN_TIER`          | `tier` missing or not one of `T1`, `T2`, `T3`      |
| 400    | `INVALID_MULTIPLIER`    | `multiplier` not a finite number in `[0.0, 10.0]` |
| 503    | `DATASTORE_UNAVAILABLE` | Backing datastore unreachable or not ready        |

### Anonymization

No field in this contract carries or requires a real entity name. Consumers
work only with coded ids and slots.

### Versioning

Breaking changes require a new versioned path prefix (e.g. `/v2`). They MUST
NOT be applied as in-place edits to `/v1`.

### Verification

```
python3 -c "import yaml,sys; d=yaml.safe_load(open('docs/api/weights.openapi.yaml')); assert d['openapi']=='3.1.0'; assert '/v1/weights' in d['paths']; s=d['components']['schemas']['EffectiveWeight']['required']; assert s==['entity_id','slot','tier','base_weight','max_weight','effective_weight']; print('contract OK')"
```
