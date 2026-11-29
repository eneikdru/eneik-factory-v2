# Internal Delivery Notes

## Decision Record: Subtraction-First Gate for Weighted Entity Registry & Blind Leak Guard

- **Slice:** Internal work item 1 (BARCAN-TAG-09) from wishlist 7c7ada6f-d12f-4f30-a2f4-db3d09755f5d
- **Status:** Accepted
- **Decision owner:** BARCAN-TAG-09 (Technical Lead)
- **Next owner role:** BARCAN-TAG-02 (Backend Dev) — implement the single registry service and wire the single guard into the audit path.

### Context

The epic requires a weighted entity registry (T3 base=5.0/max=8.0 >> T2 base=2.5/max=4.0 >> T1 base=1.0/hard ceiling 1.5, with `effective_weight = min(max_weight, base_weight * runtime_multiplier)`) and a blind leak guard that blocks PRs containing blocked hash tokens. The governing constraint is subtraction-first: the shipped gate must be **one registry plus one guard**, with no redundant layer.

### Decision

Ship exactly two artifacts:

1. **One registry service** — loads `docs/factory-2.0/ONTOLOGY_ENTITIES.json`, computes `effective_weight = min(max_weight, base_weight * runtime_multiplier)`, and enforces the T1 hard ceiling of 1.5 unconditionally.
2. **One guard implementation** — `scripts/entity_leak_guard.py`, invoked as a hard blocking gate from `scripts/audit_pr.py` and `LocalVerificationRunner`.

No other abstraction is introduced for this slice.

### Rejected Alternatives and Their Concrete Costs

| Alternative | Concrete cost that justified rejection |
|---|---|
| **Per-surface scanners** (a separate scanner per surface: PR diff, commit message, file content, artifact) | Each surface duplicates token-matching logic and its own blocked-token source of truth. Four surfaces means four places to update when the blocked list changes, four failure modes to test, and a real risk of divergent verdicts (one surface passes, another blocks) for the same PR. Rejected: multiplicative maintenance and inconsistent gate outcomes for zero added detection capability over a single scanner run on the union of surfaces. |
| **Reversible name-translation table** (map entity names to pseudonyms and back) | Requires a persisted bidirectional mapping, a migration for that mapping, and a consistency guarantee between the table and the registry. It also creates a new leak surface: the translation table itself becomes sensitive data that must be guarded, so the guard would have to guard its own dependency. Rejected: adds a schema, a stateful component, and a second thing to protect, while the slice only needs detection, not reversible anonymisation. |
| **Second anonymisation layer in another service** | Introduces a cross-service contract, network hop, and deployment coupling for a capability the registry already provides in-process. Any change to weight semantics would need coordinated releases in two services, and the second layer would need its own tests to prove it does not diverge from the registry. Rejected: distributed-systems cost (contract versioning, partial-failure handling, dual test surface) for a single-process concern. |

### Inventory Check

When checked against the tree, the delivered code must contain **exactly one** registry service and **exactly one** guard implementation. No superseded variant (an older scanner, a duplicate weight calculator, a legacy anonymiser) may remain. If a superseded variant is found during review, it is deleted in the same PR rather than left dormant.

### Single Allowed Extension Point

A later contributor who needs new weight behaviour or new anonymisation behaviour must extend **the registry service's weight resolution** (the `effective_weight` computation and its tier table) — that is the one and only extension point. They must **not** add a parallel weight calculator, a second guard, or a second anonymisation layer. New blocked tokens are added to the existing blocked-token source consumed by the single guard; they do not justify a new scanner.

### Verification

- Falsification test 1: T1 never exceeds 1.5 under any `runtime_multiplier`.
- Falsification test 2: the guard catches an injected blocked hash token and returns non-zero.
- Inventory check: one registry service, one guard implementation, no superseded variant.

### Follow-ups (not in this slice)

- None recorded. Any additional surface or reversible anonymisation is explicitly out of scope and would require a new decision record superseding this one.
