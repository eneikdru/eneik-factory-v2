package com.eneik.factory.orchestration;

/**
 * The single shared weighting function used for candidate ordering (ADR-003 section 4).
 *
 * <p>No second weighting formula may exist in the codebase. Any ordering of candidates must
 * call {@link #of(Candidate)}.
 */
public final class EffectiveWeight {

    private EffectiveWeight() {
    }

    /**
     * Computes the effective weight of a candidate.
     *
     * <p>The weight is the candidate's base weight scaled by its tier multiplier. The result is
     * deterministic and depends only on the candidate's own fields.
     */
    public static double of(Candidate candidate) {
        if (candidate == null) {
            throw new IllegalArgumentException("candidate must not be null");
        }
        return candidate.getBaseWeight() * candidate.getTier().getMultiplier();
    }
}
