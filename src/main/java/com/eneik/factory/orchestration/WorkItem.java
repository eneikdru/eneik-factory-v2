package com.eneik.factory.orchestration;

/**
 * A candidate work item the engine may select next.
 *
 * <p>{@code effectiveWeight} is the single ordering key. It is supplied by
 * the caller from the shared effective_weight function; this class does not
 * compute a second formula.
 */
public final class WorkItem {

    private final String id;
    private final double effectiveWeight;

    public WorkItem(String id, double effectiveWeight) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (Double.isNaN(effectiveWeight) || Double.isInfinite(effectiveWeight)) {
            throw new IllegalArgumentException("effectiveWeight must be finite");
        }
        this.id = id;
        this.effectiveWeight = effectiveWeight;
    }

    public String getId() {
        return id;
    }

    public double getEffectiveWeight() {
        return effectiveWeight;
    }
}
