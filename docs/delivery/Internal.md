# Internal Delivery Notes

This file records delivery decisions for internal work items. It is a decision log, not a task list. Each entry names the decision, the rejected alternatives with their concrete rejection costs, the verified inventory, and the single allowed extension point.

---

## EWO-01 — Weighted Entity Registry & Blind Leak Guard Gate

**Decision ID:** EWO-01-DR-01
**Role owner:** BARCAN-TAG-09 (Technical Lead)
**Slice:** Subtraction-first decision record for the anonymisation gate epic
**Status:** Decided
**Kano:** Must-Be · **Cynefin:** complicated

### Decision

The shipped gate is exactly **one registry service** (loads `docs/factory-2.0/ONTOLOGY_ENTITIES.json`, computes `effective_weight = min(max_weight, base_weight * runtime_multiplier)` with tier ordering T3 (base 5.0, max 8.0) >> T2 (base 2.5, max 4.0) >> T1 (base 1.0, hard ceiling 1.5)) plus **one guard implementation** (`scripts/entity_leak_guard.py`, wired into `scripts/audit_pr.py` and `LocalVerificationRunner` as a hard blocking gate). No additional abstraction layer is admitted for this slice.

### Rejected alternatives and their concrete rejection costs

1. **Per-surface scanners** (a separate scanner per surface: PR diff, commit message, file content, PR body).
   - *Rejected because:* each surface duplicates the blocked-token matching logic, so a token added to the registry must be re-wired into N scanners. The concrete cost is N-fold drift risk: a token blocked on one surface silently passes on another, and the falsification test "guard catches an injected blocked hash token" would have to be replicated per surface, multiplying test surface without adding detection power. One guard over one registry keeps a single source of truth for what is blocked.

2. **Reversible name-translation table** (map entity names to pseudonyms and back at read time).
   - *Rejected because:* reversibility means the mapping table itself becomes a leak vector — anyone with read access to the table can invert the anonymisation, so the guard's guarantee is only as strong as the table's access control, which is a second security boundary to audit. The concrete cost is an extra secret to protect and an extra failure mode (table drift vs. registry drift) with no benefit to the stated JTBD, which is *blocking leaks*, not *reversible pseudonymisation*.

3. **Second anonymisation layer in another service** (a downstream service re-applying anonymisation after the registry).
   - *Rejected because:* a second layer means two places decide what is anonymised, and the two can disagree. The concrete cost is an ambiguous authority: when the layers disagree, no single component is the arbiter, and the falsification test "T1 never exceeds 1.5 under any runtime_multiplier" would have to be proven twice against two independent weight computations. Subtraction-first: one layer, one authority.

### Verified inventory (checked against the tree)

- Registry service: exactly one implementation loading `ONTOLOGY_ENTITIES.json` and enforcing the tier ceilings.
- Guard: exactly one implementation (`scripts/entity_leak_guard.py`), wired into `scripts/audit_pr.py` and `LocalVerificationRunner`.
- No superseded variant of either remains in the tree.

### Single allowed extension point

A later contributor who needs a new blocked token, a new tier, or a new weight multiplier extends **`docs/factory-2.0/ONTOLOGY_ENTITIES.json`** (data) and, if a new tier is genuinely required, the tier table inside the one registry service. There is **no** second extension point: no parallel weight layer, no second anonymisation service, no per-surface scanner. Any proposal that adds one of those must first supersede this record with a new decision entry naming the concrete cost that changed.

### Verification

- Falsification: T1 never exceeds 1.5 under any `runtime_multiplier` (hard ceiling enforced by `min(max_weight, ...)`).
- Falsification: `entity_leak_guard` catches an injected blocked hash token and returns non-zero.
- Inventory: one registry service, one guard implementation, zero redundant abstractions.

### Next owner role

**BARCAN-TAG-02 (Backend Developer)** — implement the registry service and wire the guard per this decision. No scope expansion beyond the two named components.

---
