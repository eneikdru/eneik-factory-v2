package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * A single ranked retrieval slot for a run: the entity code, its effective
 * weight, and the tier that produced the weight.
 *
 * <p>The field names are rigid designators: {@code entityCode}, {@code weight}
 * and {@code tier} mean the same thing everywhere this type is consumed.
 */
public final class RetrievalSlot {

    private final String entityCode;
    private final double weight;
    private final String tier;
    private final int rank;

    public RetrievalSlot(String entityCode, double weight, String tier, int rank) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.weight = weight;
        this.tier = Objects.requireNonNull(tier, "tier");
        this.rank = rank;
    }

    public String getEntityCode() {
        return entityCode;
    }

    public double getWeight() {
        return weight;
    }

    public String getTier() {
        return tier;
    }

    public int getRank() {
        return rank;
    }
}
