# Internal Delivery Notes

This file records delivery decisions and handoffs for internal work items. It is a decision log, not a task list.

---

## Decision Record: Subtraction-First Review for Weighted Entity Registry & Blind Leak Guard (EWO-01)

- **Work item:** Internal work item 1 (BARCAN-TAG-09), wishlist `7c7ada6f-d12f-4f30-a2f4-db3d09755f5d`
- **Decision owner:** BARCAN-TAG-09 (Technical Lead)
- **Status:** Decided — implementation handed off
- **Kano:** Must-Be · **Cynefin:** complicated

### JTBD

When implementing the subtraction-first review for this epic, I want a written decision record naming which candidate abstractions were rejected and why, so that the shipped gate stays one registry plus one guard with no redundant layer.

### Decision

The epic ships **exactly two artifacts**:

1. **One registry service** that loads `docs/factory-2.0/ONTOLOGY_ENTITIES.json` and computes
   `effective_weight = min(max_weight, base_weight * runtime_multiplier)` with the tier ordering
   T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, hard ceiling 1.5).
2. **One guard implementation** (`scripts/entity_leak_guard.py`) wired into `scripts/audit_pr.py` and
   `LocalVerificationRunner` as a hard blocking gate.

No third layer is introduced. Subtraction-first means the default answer to "should we add another
abstraction here?" is **no**, and the burden of proof sits with the proposer.

### Rejected alternatives and the concrete cost that justified rejection

| Candidate abstraction | Concrete cost that justified rejection |
|---|---|
| **Per-surface scanners** (a separate leak scanner per surface: PR audit, local runner, CI, docs) | N scanners means N copies of the blocked-token list and N places to update when the list changes. Each copy is an independent drift surface; a token added to one scanner silently passes the others. Cost: unbounded maintenance fan-out and a false-negative class that grows with every new surface. Rejected in favour of one guard invoked from every surface. |
| **Reversible name-translation table** (map real entity names to pseudonyms and back at read time) | Requires a second persistent store of the mapping, a lifecycle for rotation, and an access-control story for the reverse direction — i.e. a new secret to protect and a new way to leak it. It also makes the guard's correctness depend on the table being in sync with the registry. Cost: a new stateful component plus a new secret, for a capability (reversibility) the epic never asked for. Rejected; the guard blocks on hashes, which need no reverse map. |
| **Second anonymisation layer in another service** | Duplicates the anonymisation contract across a service boundary, so the two layers must be kept behaviourally identical by convention rather than by construction. Any divergence produces either double-anonymised output or a gap between layers. Cost: a distributed invariant with no single owner, plus cross-service integration and deployment surface for zero additional guarantee. Rejected; one layer, one owner. |

### Inventory check (acceptance criterion)

When the delivered code is checked against the tree, the expected inventory is:

- exactly **one** registry service implementation;
- exactly **one** guard implementation (`scripts/entity_leak_guard.py`);
- **no** superseded variant of either remains in the tree.

If a reviewer finds a second variant, that is a defect against this record, not an acceptable parallel implementation.

### Single allowed extension point

A later contributor who wants to add a parallel weight scheme or a second anonymisation layer must
extend **the existing registry service's weight computation** (the `effective_weight` function and its
tier table) or **the existing guard's blocked-token source** — and only there. There is no sanctioned
second extension point. Any proposal that requires a new service, a new scanner, or a new translation
store is out of bounds by this record and must come back through BARCAN-TAG-09 as a new wishlist item
with its own cost justification.

### Falsification tests the implementation must satisfy

1. T1 never exceeds 1.5 under any `runtime_multiplier`.
2. `entity_leak_guard` catches an injected blocked hash token and returns non-zero.
3. Zero redundant abstractions: the inventory above holds.

### Handoff

- **Next owner role:** BARCAN-TAG-02 (Backend Developer) — implement the single registry service and
  wire the single guard into `scripts/audit_pr.py` and `LocalVerificationRunner`, with the three
  falsification tests above.
- **Scope note:** this record does not authorise any implementation beyond the two artifacts named
  above. Database schema is untouched by this slice; the reserved Flyway version is not used.
- **Verification for this record:** the file exists at `docs/delivery/Internal.md` and contains the
  rejected-alternatives table, the inventory check, and the single extension point named above.
