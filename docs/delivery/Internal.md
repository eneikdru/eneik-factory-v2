# Internal Delivery Notes

This file holds internal delivery decisions produced by the delivery-management role. It is a decision log, not a task list: each entry records what was decided, what was rejected, and who owns the next concrete step.

---

## DR-001 — Subtraction-first decision record: weighted entity registry & blind leak guard

**Slice:** EWO-01 — Weighted Entity Registry & Blind Leak Guard Gate (Factory 2.0)
**Decision owner:** BARCAN-TAG-09 (Technical Lead / delivery management)
**Status:** Accepted
**Date:** 2026-11-29

### 1. Decision

The shipped gate is exactly two artifacts and nothing else:

1. **One registry service** that loads `docs/factory-2.0/ONTOLOGY_ENTITIES.json` and computes
   `effective_weight = min(max_weight, base_weight * runtime_multiplier)` with the tier ordering
   T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, hard ceiling 1.5).
2. **One guard implementation** — `scripts/entity_leak_guard.py` — wired into `scripts/audit_pr.py`
   and `LocalVerificationRunner` as a hard blocking gate that returns non-zero on a detected
   blocked hash token.

No third layer is introduced. The subtraction-first rule is the acceptance bar: if a proposed
change cannot be expressed as an edit to one of these two artifacts, it is out of scope for this
gate and must be raised as a separate wishlist item.

### 2. Rejected alternatives and their concrete costs

| Alternative | Concrete cost that justified rejection |
|---|---|
| **Per-surface scanners** (a separate leak scanner per surface: PR audit, local runner, CI job) | Each surface duplicates the token-matching logic, so a fix to the blocked-token set must be applied N times; drift between copies is silent because each scanner passes its own tests. It also multiplies the blocking-gate wiring in `audit_pr.py` and `LocalVerificationRunner`, which is exactly the redundant layer the subtraction-first constraint forbids. |
| **Reversible name-translation table** (map entity names to opaque aliases and back) | Requires a second source of truth that must stay in sync with `ONTOLOGY_ENTITIES.json`; every rename becomes a two-sided migration, and a stale reverse mapping silently re-identifies an entity the guard was meant to hide. It also adds a persistence surface (and therefore a schema/migration obligation) for a gate that otherwise needs no database at all. |
| **Second anonymisation layer in another service** | Splits the guarantee across a process boundary: the registry can no longer prove that a leaked token was blocked, because the blocking decision happens downstream. It doubles the deployment and observability surface for one invariant, and creates an ordering dependency (which layer runs first) that no single test can falsify. |

### 3. Inventory check (verified against the tree)

When the delivered code lands, the record's inventory must match the tree:

- exactly **one** registry service implementing the weighted `effective_weight` formula;
- exactly **one** guard implementation (`scripts/entity_leak_guard.py`) invoked by both
  `scripts/audit_pr.py` and `LocalVerificationRunner`;
- **no** superseded variant of either (no second scanner module, no alias table, no parallel
  anonymiser) remains in the tree.

If a reviewer finds a second implementation of either artifact, the correct action is deletion of
the duplicate, not reconciliation of the two.

### 4. The single allowed extension point

A later contributor who wants a parallel weight or a new anonymisation behaviour must extend the
**registry service's weight resolution** — specifically the `effective_weight` computation and its
tier table — and nothing else. The guard stays a pure consumer of the registry's blocked-token set;
it must never grow its own weighting or anonymisation logic. Any proposal that cannot be expressed
as a change to the registry's weight resolution is a new decision record, not an extension of this
gate.

### 5. Falsification obligations carried by this decision

The decision is only meaningful if these remain provable:

- T1 never exceeds 1.5 under any `runtime_multiplier` (the hard ceiling is a `min`, not a clamp
  applied after the fact);
- `entity_leak_guard` catches an injected blocked hash token and returns non-zero;
- zero redundant abstractions, per the inventory check in §3.

### 6. Next owner and next step

**Next owner role:** BARCAN-TAG-02 (Backend Dev).
**Next step:** implement the single registry service with the `effective_weight` formula and the
T1/T2/T3 tier table, then wire the existing `scripts/entity_leak_guard.py` into `scripts/audit_pr.py`
and `LocalVerificationRunner` as a blocking gate, with the two falsification tests named in §5.

No implementation scope is opened by this record. This note is a decision file, not a task list;
the follow-up work is tracked as the EWO-01 slice itself.

### 7. Verification of this record

This change is documentation-only. Verification command and expected result:

```
git diff --stat -- docs/delivery/Internal.md
```

Expected: a single file changed, no source, schema, or migration files touched. No Flyway migration
is required by this decision.
