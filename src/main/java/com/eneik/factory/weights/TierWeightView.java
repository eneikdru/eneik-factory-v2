package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;

/**
 * Read model for the effective weights of all entities belonging to a single tier.
 *
 * <p>The tier is echoed verbatim so that a caller querying an empty tier receives a
 * well-formed response rather than an error. Entities are ordered by effective weight
 * descending; ties are broken by entity code ascending so the ordering is total and
 * deterministic.</p>
 */
public final class TierWeightView {

    private final Tier tier;
    private final List<WeightedEntity> entities;

    public TierWeightView(Tier tier, List<WeightedEntity> entities) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.entities = List.copyOf(Objects.requireNonNull(entities, "entities"));
    }

    public Tier getTier() {
        return tier;
    }

    public List<WeightedEntity> getEntities() {
        return entities;
    }
}
