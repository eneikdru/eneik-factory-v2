package com.eneik.factory.v2.orchestration;

import java.util.Objects;

/**
 * A candidate work item that the engine may select next.
 *
 * <p>Immutable value object. Ordering is never computed here; it is delegated to
 * {@link EffectiveWeight} so that exactly one formula exists in the codebase.
 */
public final class Candidate {

    private final String id;
    private final Tier tier;
    private final double bonus;

    public Candidate(String id, Tier tier, double bonus) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.tier = Objects.requireNonNull(tier, "tier must not be null");
        if (!Double.isFinite(bonus) || bonus < 0.0d) {
            throw new IllegalArgumentException("bonus must be finite and non-negative: " + bonus);
        }
        this.bonus = bonus;
    }

    public String id() {
        return id;
    }

    public Tier tier() {
        return tier;
    }

    public double bonus() {
        return bonus;
    }

    /**
     * Effective weight of this candidate, computed by the shared function.
     *
     * @return the effective weight
     */
    public double effectiveWeight() {
        return EffectiveWeight.of(tier, bonus);
    }

    @Override
    public String toString() {
        return "Candidate{" + id + ", " + tier + ", bonus=" + bonus + "}";
    }
}
