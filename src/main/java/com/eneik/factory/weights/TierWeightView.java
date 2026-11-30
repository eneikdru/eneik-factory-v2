package com.eneik.factory.weights;

import java.util.Collections;
import java.util.List;

/**
 * Read-model projection: the effective weights of all entities in one tier.
 *
 * <p>The tier is always echoed, even when {@link #entities()} is empty, so the operator
 * can distinguish "tier exists but is empty" from "tier was not requested".
 */
public final class TierWeightView {

    private final Tier tier;
    private final List<WeightedEntity> entities;

    public TierWeightView(Tier tier, List<WeightedEntity> entities) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        this.tier = tier;
        this.entities = entities == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(entities);
    }

    public Tier tier() {
        return tier;
    }

    public String tierCode() {
        return tier.code();
    }

    public List<WeightedEntity> entities() {
        return entities;
    }

    public boolean isEmpty() {
        return entities.isEmpty();
    }
}
