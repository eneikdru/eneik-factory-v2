# Retrieval Inspection API

Read-only endpoint that exposes a retrieval run's ranked slots so the operator
UI can compare weighted and unweighted outcomes.

## Endpoints

### `GET /api/retrieval/runs/{runId}`

Returns the run with its ranked slots, each carrying `slotIndex`, `entityId`,
`effectiveWeight`, `baseWeight` and `tier`, plus the run-level
`tieBreakDescription` that explains how equal effective weights were ordered.

### `GET /api/retrieval/runs?limit={limit}`

Returns at most `limit` runs (default 20, maximum 200) in a stable total order:
`rankedAt` descending, then `runId` ascending. The secondary key is required so
that two runs sharing a timestamp cannot swap places between calls.

## Response envelope

Success:

```json
{ "status": 200, "data": { "runId": "...", "rankedAt": "...", "tieBreakDescription": "...", "slots": [] } }
```

Failure:

```json
{ "status": 404, "error": { "code": "RUN_NOT_FOUND", "message": "retrieval run not found" } }
```

## Status codes

| Code | Meaning |
|------|---------|
| 200  | Success |
| 400  | Invalid request (blank run id, limit out of range) |
| 401  | Missing or invalid credentials |
| 404  | Run id not found |

Authentication is evaluated before any repository access, so an
unauthenticated caller never causes run data to be read.

## Scope note

This slice is transport-agnostic and backed by an in-memory repository. Wiring
the controller to an HTTP framework and a persistent store is a separate slice.
