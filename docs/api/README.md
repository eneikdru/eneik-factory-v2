# API Contracts

This directory holds the machine-readable API contracts shared between the
backend and the operator UI. Contracts are specifications, not implementations:
both sides build against them independently.

## Effective weights (v1)

- Contract: [`weights-v1.openapi.yaml`](./weights-v1.openapi.yaml)
- Base path: `/v1`
- Read model: `GET /v1/weights?tier=T1|T2|T3[&multiplier=<0..10>]`

### Response shape

The response is a list of weight records. Each record carries:

| Field             | Type   | Meaning                                              |
| ----------------- | ------ | ---------------------------------------------------- |
| `entityId`        | string | Coded entity id, `ENT-001`..`ENT-086`                 |
| `slot`            | string | Slot id, `SLOT-00`..`SLOT-12`                        |
| `tier`            | string | `T1`, `T2` or `T3`                                   |
| `baseWeight`      | number | Tier base weight (T1 1.0, T2 2.5, T3 5.0)            |
| `maxWeight`       | number | Tier ceiling (T1 1.5, T2 4.0, T3 8.0)                |
| `effectiveWeight` | number | Weight after multiplier and ceiling enforcement      |

No field requires knowledge of a real entity name. Consumers must treat the
`items` array as unordered.

### Error cases

| Status | Code                    | When                                                   |
| ------ | ----------------------- | ------------------------------------------------------ |
| 400    | `INVALID_MULTIPLIER`    | `multiplier` present but not in the interval (0, 10]    |
| 400    | `UNKNOWN_TIER`          | `tier` present but not one of `T1`, `T2`, `T3`          |
| 404    | `UNKNOWN_TIER`          | `tier` valid in shape but absent from the weight model |
| 503    | `DATASTORE_UNAVAILABLE` | Backing store unreachable or not ready                 |

### Versioning

Breaking changes are published under a new path prefix (`/v2`) and are never
applied as in-place edits to `/v1`. Additive, optional-only changes may be
published within `/v1` with a minor bump of `info.version`.

### Verification

The contract is YAML and is validated by parsing it. Run from the repository
root:

```bash
python3 -c "import yaml,sys; d=yaml.safe_load(open('docs/api/weights-v1.openapi.yaml')); assert d['openapi'].startswith('3.1'); assert '/v1/weights' in d['paths']; print('OK')"
```
