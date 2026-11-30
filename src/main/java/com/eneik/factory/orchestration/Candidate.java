package com.eneik.factory.orchestration;

/**
 * A candidate work item that the engine may select next.
 *
 * @param id       stable identifier
 * @param tier     weighting tier
 * @param rawWeight raw weight before clamping
 * @param sequence deterministic tie-breaker (lower wins)
 */
public record Candidate(String id, EffectiveWeight.Tier tier, double rawWeight, long sequence) {

    public Candidate {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
    }

    /** Effective weight, delegated to the single shared function. */
    public double effectiveWeight() {
        return EffectiveWeight.of(tier, rawWeight);
    }
}
