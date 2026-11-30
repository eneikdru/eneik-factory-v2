# API Contract — Weights

## GET /api/weights

Returns the tier hierarchy with computed effective weights.

### Query parameters

| Name | Type | Required | Description |
|------|------|----------|-------------|
| `tier` | string | no | Filter to a single tier: `T1`, `T2`, or `T3`. Omit for all tiers. |

### Response 200

```json
{
  "tiers": [
    {
      "id": "T3",
      "label": "T3 — Modern",
      "ceiling": 8.0,
      "entities": [
        { "id": "ENT-001", "label": "ENT-001", "baseWeight": 5.0, "effectiveWeight": 5.0 }
      ]
    }
  ]
}
```

### Field semantics

- `ceiling` — hard upper bound for the tier's effective weight.
- `baseWeight` — declared base weight for the entity.
- `effectiveWeight` — computed weight, clamped to the tier ceiling.

### Ordering invariant

Tiers are returned in descending priority order: `T3` (ceiling 8.0) > `T2` (ceiling 4.0) > `T1` (ceiling 1.5).

### Errors

- `4xx` — malformed request.
- `5xx` — server error; client should surface a retry action.
