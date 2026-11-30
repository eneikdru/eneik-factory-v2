# Run Status Operator Contract

Machine-readable source of truth: [`run-status.openapi.yaml`](./run-status.openapi.yaml).

This note is a human-readable companion to the OpenAPI document. The OpenAPI
document is normative; this note exists only to explain intent and to record
assumptions for reviewers.

## Purpose

Backend (BARCAN-TAG-02) and operator UI (BARCAN-TAG-11) build against one fixed
run-status response shape so they can proceed in parallel without contract
drift. The contract is grounded in the existing orchestration domain model
(`OrchestrationRun`, `RunStatus`, `StageExecution`, `StageAttempt`).

## Endpoint

`GET /api/runs/{runId}/status`

Returns a cheap, poll-friendly snapshot of a single run's status.

## Response shape (summary)

| Field                | Type                | Notes                                                       |
|----------------------|---------------------|-------------------------------------------------------------|
| `runId`              | uuid                | Stable run identifier.                                      |
| `version`            | int64 (monotonic)   | Increments exactly when observable status changes.          |
| `state`              | enum                | `PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `CANCELLED`.|
| `currentStage`       | string \| null      | Stage currently executing, or null.                         |
| `lastCompletedStage` | string \| null      | Most recently completed stage, or null.                     |
| `attemptCounts`      | map<string,int32>   | Attempts per stage; only attempted stages appear.           |
| `failureReason`      | string \| null      | Present only when the run has failed.                       |
| `updatedAt`          | date-time           | Timestamp of the last observable status change.             |

## Error cases

| HTTP | `code`                  | Meaning                                              |
|------|-------------------------|------------------------------------------------------|
| 404  | `RUN_NOT_FOUND`         | Unknown run id.                                      |
| 409  | `ILLEGAL_TRANSITION`    | Run exists but cannot be reported in its current state. |
| 503  | `DATASTORE_UNAVAILABLE` | Run store is temporarily unreachable; retry with backoff. |

## Cheap polling

When no transition has occurred since the caller's last poll, the response is
still cheap: it carries the same monotonic `version` value and does **not**
include full transition history. Consumers that need history must call the
dedicated history endpoint (out of scope for this slice).

## Non-goals

- No internal worker implementation details (pool names, worker ids, thread
  names, retry internals, scheduler internals) appear in any field.
- No full transition history in this endpoint.
- No database schema change is introduced by this slice.

## Assumptions

- The `state` enum mirrors the existing `RunStatus` domain enum; if that enum
  gains a value, this contract must be revised in the same change.
- `version` is maintained by the backend and is monotonic per run; the exact
  storage mechanism is a backend implementation detail and is not part of this
  contract.
