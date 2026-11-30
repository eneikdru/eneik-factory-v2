package com.eneik.factory.registry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Ranks registry entities by their resolved effective weight, descending.
 *
 * The ranking path is the only consumer of {@link WeightResolver}; it stores
 * the resolved weight alongside the entity so downstream code never has to
 * recompute it.
 */
public final class EntityRanking {

    public static final class Ranked {
        private final RegistryEntity entity;
        private final double effectiveWeight;

        Ranked(RegistryEntity entity, double effectiveWeight) {
            this.entity = entity;
            this.effectiveWeight = effectiveWeight;
        }

        public RegistryEntity entity() {
            return entity;
        }

        public double effectiveWeight() {
            return effectiveWeight;
        }
    }

    private final WeightResolver resolver;

    public EntityRanking(WeightResolver resolver) {
        this.resolver = resolver;
    }

    public List<Ranked> rank(List<RegistryEntity> entities, double runtimeMultiplier) {
        List<Ranked> ranked = new ArrayList<>(entities.size());
        for (RegistryEntity entity : entities) {
            ranked.add(new Ranked(entity, resolver.resolve(entity, runtimeMultiplier)));
        }
        ranked.sort(Comparator.comparingDouble(Ranked::effectiveWeight).reversed());
        return ranked;
    }
}
