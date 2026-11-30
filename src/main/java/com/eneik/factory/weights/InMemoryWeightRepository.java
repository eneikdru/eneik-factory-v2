package com.eneik.factory.weights;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * In-memory {@link WeightRepository} used by the read model until a persistent adapter lands.
 *
 * <p>It stores only the flat weight snapshots, never entity history.</p>
 */
public final class InMemoryWeightRepository implements WeightRepository {

    private final List<WeightedEntity> snapshots;

    public InMemoryWeightRepository(List<WeightedEntity> snapshots) {
        this.snapshots = List.copyOf(Objects.requireNonNull(snapshots, "snapshots"));
    }

    @Override
    public List<WeightedEntity> findByTier(Tier tier) {
        return snapshots.stream()
                .filter(entity -> entity.tier() == tier)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    public List<WeightedEntity> findAll() {
        return new ArrayList<>(snapshots);
    }
}
