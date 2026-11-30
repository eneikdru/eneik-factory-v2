# API Contracts

This directory holds the machine-readable API contracts shared between backend
(BARCAN-TAG-02) and frontend (BARCAN-TAG-11). Each contract is the single source
of truth for its slice; both sides build against it in parallel.

## Contracts

| File | Slice | Version |
|------|-------|---------|
| `weights.openapi.yaml` | Effective weights read model | 1.0.0 |

## Rules

1. **Specification, not implementation.** A contract file describes endpoints,
   request/response shapes, DTOs and error cases. It contains no handler or
   component code.
2. **Anonymization.** All identifiers in a contract are coded (`ENT-###`,
   `SLOT-##`). No field may require knowledge of a real entity name.
3. **Versioned paths for breaking changes.** Removing or renaming a field,
   changing a type, or changing a status code requires a new versioned path
   (e.g. `/api/v2/...`). In-place edits to a published version are forbidden.
   Additive, backward-compatible changes may be made in place and must bump
   `info.version`.
4. **Numeric comparison.** Numeric fields cross a JSON boundary; consumers and
   tests must compare them with an explicit numeric type and a tolerance, never
   by raw ordering against a JSON-path-extracted value.

## Verification

Validate the OpenAPI document with any OpenAPI 3.1 validator, for example:

```sh
npx @redocly/cli lint docs/api/weights.openapi.yaml
```

Expected result: no errors (warnings about missing examples are acceptable).
