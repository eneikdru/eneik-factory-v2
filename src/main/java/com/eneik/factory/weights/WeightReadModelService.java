package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Operator read model for effective weights per tier.
 *
 * <p>Contract (rigid designators, BARCAN-TAG-02):
 * <ul>
 *   <li>Results are grouped by {@link Tier} and sorted by effective weight descending.</li>
 *   <li>A tier with no entities yields an empty collection with the tier echoed.</li>
 *   <li>An unknown tier is a contract violation surfaced as {@link UnknownTierException}.</li>
 *   <li>The read model streams from the repository and never loads all history rows.</li>
 * </ul>
 */
public class WeightReadModelService {

    private static final Comparator<WeightedEntity> BY_EFFECTIVE_WEIGHT_DESC =
            Comparator.comparingDouble(WeightedEntity::effectiveWeight).reversed()
                    .thenComparing(WeightedEntity::entityCode);

    private final WeightedEntityRepository repository;

    public WeightReadModelService(WeightedEntityRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * Resolve a tier from its external code. Unknown codes are a 400-range contract error.
     */
    public Tier resolveTier(String tierCode) {
        if (tierCode == null || tierCode.isBlank()) {
            throw new UnknownTierException(tierCode);
        }
        return Tier.fromCode(tierCode).orElseThrow(() -> new UnknownTierException(tierCode));
    }

    /**
     * Read model for a single tier. Empty tier yields an empty collection with the tier echoed.
     */
    public TierWeightView readTier(String tierCode) {
        Tier tier = resolveTier(tierCode);
        List<WeightedEntity> entities;
        try (Stream<WeightedEntity> stream = repository.streamByTier(tier)) {
            entities = stream.sorted(BY_EFFECTIVE_WEIGHT_DESC).toList();
        }
        return new TierWeightView(tier, entities);
    }

    /**
     * Read model across all tiers, grouped by tier and sorted by effective weight descending
     * within each tier. Every known tier is present, even when empty.
     */
    public Map<Tier, TierWeightView> readAllTiers() {
        Map<Tier, List<WeightedEntity>> grouped = new EnumMap<>(Tier.class);
        for (Tier tier : Tier.values()) {
            grouped.put(tier, new ArrayList<>());
        }
        try (Stream<WeightedEntity> stream = repository.streamAll()) {
            stream.forEach(entity -> grouped.get(entity.tier()).add(entity));
        }
        Map<Tier, TierWeightView> result = new EnumMap<>(Tier.class);
        for (Map.Entry<Tier, List<WeightedEntity>> entry : grouped.entrySet()) {
            List<WeightedEntity> sorted = entry.getValue().stream()
                    .sorted(BY_EFFECTIVE_WEIGHT_DESC)
                    .toList();
            result.put(entry.getKey(), new TierWeightView(entry.getKey(), sorted));
        }
        return result;
    }
}
