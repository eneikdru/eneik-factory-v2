# API Contracts

Machine-readable contracts live in this directory. Each contract is the single
source of truth for the endpoint shape that backend and frontend build against
in parallel.

| Contract | File | Status |
|----------|------|--------|
| Effective weights read model | [`effective-weights.openapi.yaml`](./effective-weights.openapi.yaml) | v1, frozen |

Human-readable companion for the effective-weights contract:
[`weights-contract.md`](./weights-contract.md).

## Rules

- Contracts are specifications, not implementations. Do not add handler or
  component code here.
- Breaking changes require a new versioned path (`/api/v2/...`), never an
  in-place edit of an existing version.
- All entity references use coded identifiers (`ENT-###`) and slots
  (`SLOT-##`); no contract field may require a real entity name.
