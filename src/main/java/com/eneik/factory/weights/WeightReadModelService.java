package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Operator read model for effective weights per tier.
 *
 * <p>Contract (see {@code docs/api/effective-weights.openapi.yaml}):
 * <ul>
 *   <li>results are grouped by tier and, within a tier, sorted by effective weight descending;</li>
 *   <li>a tier with no entities yields an empty collection with the tier echoed;</li>
 *   <li>an unknown tier is rejected with {@link UnknownTierException} (400-range at the API edge);</li>
 *   <li>the read is delegated to the repository so no full history is loaded into memory.</li>
 * </ul>
 */
public class WeightReadModelService {

    /**
     * Descending effective weight, then ascending entity code as a deterministic tie-break.
     * The tie-break keeps the response stable across repeated reads of equal weights.
     */
    private static final Comparator<WeightedEntity> BY_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::getEffectiveWeight).reversed()
                    .thenComparing(WeightedEntity::getEntityCode);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Reads one tier.
     *
     * @param rawTier the wire value of the requested tier
     * @return the tier view, with the tier echoed even when empty
     * @throws UnknownTierException when {@code rawTier} is not a known tier
     */
    public TierWeightView readTier(String rawTier) {
        Tier tier = Tier.requireWireValue(rawTier);
        return readTier(tier);
    }

    /**
     * Reads one tier.
     *
     * @param tier the requested tier
     * @return the tier view, with the tier echoed even when empty
     */
    public TierWeightView readTier(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        List<WeightedEntity> stored = repository.findByTierOrderByEffectiveWeightDesc(tier);
        List<WeightedEntity> ordered = new ArrayList<>(stored == null ? List.of() : stored);
        ordered.sort(BY_WEIGHT_DESC);
        return new TierWeightView(tier, ordered);
    }

    /**
     * Reads every tier, in declaration order, each group sorted by effective weight descending.
     *
     * @return one view per tier; tiers without entities are present with an empty collection
     */
    public List<TierWeightView> readAllTiers() {
        List<TierWeightView> views = new ArrayList<>(Tier.values().length);
        for (Tier tier : Tier.values()) {
            views.add(readTier(tier));
        }
        return List.copyOf(views);
    }
}
