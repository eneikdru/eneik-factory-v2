# API Contracts

Machine-readable contracts shared between backend and frontend roles.

| Contract | File | Status |
| --- | --- | --- |
| Effective weights read model | [`effective-weights.openapi.yaml`](./effective-weights.openapi.yaml) | Normative (v1) |
| Effective weights notes | [`weights-contract.md`](./weights-contract.md) | Explanatory companion |
| Weights contract (legacy draft) | [`weights-contract.openapi.yaml`](./weights-contract.openapi.yaml) | Superseded by `effective-weights.openapi.yaml` |
| Weights (legacy draft) | [`weights.openapi.yaml`](./weights.openapi.yaml) | Superseded by `effective-weights.openapi.yaml` |

## Rules

1. The OpenAPI document is normative; prose notes are explanatory only.
2. Breaking changes require a new versioned path, never an in-place edit.
3. All entity references are coded identifiers (`ENT-*`, `SLOT-*`); no
   field may require knowledge of a real entity name.
