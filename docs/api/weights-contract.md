# Effective Weights — Shared Read Contract

Status: published, version 1.0.0
Machine-readable source of truth: [`weights-contract.openapi.yaml`](./weights-contract.openapi.yaml)

This note is a reading aid. If it ever disagrees with the OpenAPI document, the
OpenAPI document wins.

## Purpose

Backend and operator UI build against one fixed shape for weight read models,
instead of negotiating the shape during implementation.

## Endpoint

`GET /api/v1/weights`

| Parameter    | In    | Required | Type   | Constraints                          |
|--------------|-------|----------|--------|--------------------------------------|
| `tier`       | query | yes      | string | one of `T1`, `T2`, `T3`              |
| `multiplier` | query | no       | number | finite, `0 < multiplier <= 10`, default `1.0` |

## Response shape

`200 OK` returns an envelope with `tier`, `multiplier` and `items`. Each item is
an object carrying exactly:

- `entity_id` — coded identifier, `ENT-001`..`ENT-086`
- `slot` — `SLOT-00`..`SLOT-12`
- `tier` — `T1` | `T2` | `T3`
- `base_weight` — tier base weight
- `max_weight` — tier hard ceiling
- `effective_weight` — base weight scaled by the multiplier, clamped to the ceiling

Items are ordered by `entity_id` ascending. Ordering is contractual.

## Tier constants

| Tier | Base weight | Max weight |
|------|-------------|------------|
| T3   | 5.0         | 8.0        |
| T2   | 2.5         | 4.0        |
| T1   | 1.0         | 1.5        |

## Error cases

| Status | `code`                  | Cause                                                        |
|--------|-------------------------|--------------------------------------------------------------|
| 400    | `UNKNOWN_TIER`          | `tier` missing or not one of `T1`, `T2`, `T3`                 |
| 400    | `INVALID_MULTIPLIER`    | `multiplier` non-numeric, non-finite, `<= 0`, or `> 10`      |
| 503    | `DATASTORE_UNAVAILABLE` | weight datastore unreachable; no partial data is returned    |

## Name-blindness

No field in this contract requires, exposes, or accepts a real entity name.
Every entity is addressed by its coded identifier and slot only. Consumers must
not expect a display name, label, or description field.

## Change policy

Any breaking change — removing or renaming a field, changing a type, changing
an enum member, changing ordering, or changing an error code — requires a new
versioned path (`/api/v2/weights`). In-place edits to `/api/v1/weights` are
prohibited. Additive, optional fields may be introduced within `v1` only if
`additionalProperties: false` is relaxed in a separately reviewed change.

## Verification

```bash
python3 -c "import yaml,sys; d=yaml.safe_load(open('docs/api/weights-contract.openapi.yaml')); assert d['openapi'].startswith('3.1'); assert '/api/v1/weights' in d['paths']; s=d['components']['schemas']['WeightEntry']['required']; assert set(s)=={'entity_id','slot','tier','base_weight','max_weight','effective_weight'}; print('contract OK')"
```
