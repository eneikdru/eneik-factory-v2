# Internal Architecture Decision: Automatic Weight Calibration Service Boundary

Status: Proposed (slice 1)
Owner: BARCAN-TAG-01 Solution Architect
Next implementation owner: BARCAN-TAG-09

## Context
JTBD: When implementing calibration for this epic, I want weight adjustments derived from A/B evidence and clamped to tier ceilings, so that the system improves itself without ever escaping the declared hierarchy.

The existing weighted pattern system has three tiers:
- T1 classic floor: base 1.0, hard cap 1.5
- T2 transition: base 2.5, cap 4.0
- T3 modern: base 5.0, cap 8.0

Automatic calibration must adjust weights only within these declared tiers, based on A/B evidence, with versioning and reversibility.

## Decision
Introduce a dedicated **Calibration Domain Service** inside the existing ranking/memory bounded context. This service:
- Consumes A/B evidence events through an Anti-Corruption Layer (ACL) from the A/B Shadow Polygon (no direct cross-service DB access).
- Computes candidate weight adjustments using a deterministic, injectable evidence policy.
- Clamps every candidate adjustment to the tier ceiling of the entity being calibrated: T1 <= 1.5, T2 <= 4.0, T3 <= 8.0.
- Writes every successful adjustment as a new versioned calibration record with atomic guarded update (`UPDATE ... WHERE calibration_version = previous_version`). The new version contains a full snapshot of adjusted weights.
- Records every clamp event (attempted value, clamped value, reason) in the same transaction.
- Records every skipped cycle (no adjustment) with reason, e.g. "insufficient evidence" and the evidence window examined.
- Supports reversal by restoring the exact previous version snapshot when a reversal request is applied.

## Service Boundary
- The Calibration Domain Service is part of the **Memory/Ranking bounded context** (where effective_weight and Memorilla K=16 live).
- It must not own A/B experiment definitions, worker quality metrics, or entity catalog. Those remain in their respective contexts.
- It reads evidence through the ACL and writes only to the weight/calibration tables of its own context.
- No direct SQL into other services' databases.

## Data Flow (within this slice)
1. A/B Shadow Polygon emits evidence event with window key and tier/entity IDs.
2. Calibration service receives event via ACL, accumulates evidence per window.
3. On cycle trigger, evidence policy is evaluated.
4. If evidence is insufficient, cycle is marked `skipped` with reason; no weight change.
5. If evidence is sufficient, candidate adjustments are computed.
6. Each candidate is clamped against the tier's hard ceiling.
7. If any clamp occurs, clamp details are recorded.
8. A new calibration version is written atomically with full weight snapshot.
9. Reversal request selects previous version and restores snapshot exactly.

## Invariants
- No entity's weight can ever exceed its tier ceiling after calibration.
- Every successful adjustment has a monotonically increasing calibration version and a retrievable previous snapshot.
- Every adjustment or skip is auditable with evidence window and reason.
- Calibration is reversible: applying reversal to version N-1 restores exactly the previous weight values.
- All randomness/time sources injected; deterministic tests use fixed seeds.

## Out of Scope (for this slice)
- Implementing the actual evidence accumulation pipeline beyond the boundary contract.
- Building UI or admin endpoints.
- Changing database schema; if later needed, use Flyway version V20261129223435030 (reserved).
- Cross-tier weight promotion/demotion logic.

## Verification Command (for this ADR)
`grep -n 'T1 <= 1.5' docs/architecture/Internal.md && grep -n 'skipped' docs/architecture/Internal.md && echo PASS`
Expected result: lines matching and PASS.
