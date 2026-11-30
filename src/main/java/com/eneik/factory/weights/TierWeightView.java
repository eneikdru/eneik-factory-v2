package com.eneik.factory.weights;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * One tier's slice of the effective-weight read model.
 *
 * <p>The tier is always echoed, even when {@code entities} is empty, so an operator can
 * distinguish "this tier has nothing" from "this tier was not asked for".
 */
public final class TierWeightView {

    private final Tier tier;
    private final List<WeightedEntity> entities;

    public TierWeightView(Tier tier, List<WeightedEntity> entities) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.entities = Collections.unmodifiableList(List.copyOf(Objects.requireNonNull(entities, "entities")));
    }

    public Tier getTier() {
        return tier;
    }

    public List<WeightedEntity> getEntities() {
        return entities;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TierWeightView)) {
            return false;
        }
        TierWeightView that = (TierWeightView) other;
        return tier == that.tier && entities.equals(that.entities);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tier, entities);
    }

    @Override
    public String toString() {
        return "TierWeightView{tier=" + tier + ", entities=" + entities.size() + '}';
    }
}
