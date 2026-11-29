# Delivery Decision: runtime_multiplier Provenance and Single Extension Point

Status: Accepted
Slice: Internal UI work item 1 (BARCAN-TAG-09)
Author: BARCAN-TAG-09
Next owner role: BARCAN-TAG-09 (future calibration task; no other role may add a duplicate resolver)

## Decision
runtime_multiplier is supplied externally by the runtime/registry caller. It is not computed inside the resolver. The resolver validates that it is a finite, non-negative number and clamps the final effective weight as `effective_weight = min(max_weight, base_weight * runtime_multiplier)`. Automatic weight calibration is out of scope for this brief.

## Rejected alternatives
- Per-consumer weight calculation: each consumer could apply its own multiplier outside the resolver clamp, allowing a tier to exceed its cap (e.g. T1 > 1.5) and making results unreproducible.
- Weights stored per service: separate per-service base/max values can drift and bypass the central clamp, reintroducing cap violations and losing reproducibility across runs.
- Unbounded multiplier: without `min(max_weight, ...)`, any runtime_multiplier could push effective_weight above the tier ceiling, directly violating T1/T2/T3 caps.

## Single implementation inventory
The effective-weight formula exists in exactly one place: the registry service resolver method. This delivery record does not add code, so it introduces no second implementation. Future calibration must extend this resolver only.

## Extension point for future calibration
A future calibration task must modify the same resolver clamp/validation block (the single method that computes effective_weight). No new resolver, per-service layer, or separate formula is permitted.

## Verification
`grep -R "effective_weight = min" docs/delivery/Internal.md` returns this record. No code paths are added.
