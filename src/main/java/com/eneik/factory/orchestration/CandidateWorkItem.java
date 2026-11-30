package com.eneik.factory.orchestration;

import java.util.Objects;

/**
 * A candidate work item the engine may select next.
 *
 * <p>Its {@code effectiveWeight} is always produced by
 * {@link EffectiveWeight#of(EffectiveWeight.Tier, double)}; no other formula exists.
 */
public final class CandidateWorkItem {

    private final String id;
    private final EffectiveWeight.Tier tier;
    private final double boost;

    public CandidateWorkItem(String id, EffectiveWeight.Tier tier, double boost) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        this.id = id;
        this.tier = Objects.requireNonNull(tier, "tier");
        this.boost = boost;
        // Validate eagerly through the shared function so an invalid boost fails at construction.
        EffectiveWeight.of(tier, boost);
    }

    public String id() {
        return id;
    }

    public EffectiveWeight.Tier tier() {
        return tier;
    }

    public double effectiveWeight() {
        return EffectiveWeight.of(tier, boost);
    }
}
