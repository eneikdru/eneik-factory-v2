package com.example.registry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Weighted entity registry.
 *
 * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier)
 *
 * <p>Invariants: T3 (base 5.0, max 8.0) &gt;&gt; T2 (base 2.5, max 4.0) &gt;&gt; T1
 * (base 1.0, hard ceiling 1.5). Malformed multipliers are rejected with a
 * coded validation error rather than silently clamped.
 */
public final class WeightedEntityRegistry {

    public static final String ERR_NULL_MULTIPLIER = "REGISTRY_NULL_MULTIPLIER";
    public static final String ERR_NON_FINITE_MULTIPLIER = "REGISTRY_NON_FINITE_MULTIPLIER";
    public static final String ERR_NEGATIVE_MULTIPLIER = "REGISTRY_NEGATIVE_MULTIPLIER";
    public static final String ERR_UNKNOWN_ENTITY = "REGISTRY_UNKNOWN_ENTITY";

    private final Map<String, Tier> tiers = new LinkedHashMap<>();
    private final Map<String, String> entityTier = new LinkedHashMap<>();

    public WeightedEntityRegistry() {
        tiers.put("T1", new Tier("T1", 1.0, 1.5, true));
        tiers.put("T2", new Tier("T2", 2.5, 4.0, false));
        tiers.put("T3", new Tier("T3", 5.0, 8.0, false));
    }

    public void register(String entityId, String tierName) {
        if (!tiers.containsKey(tierName)) {
            throw new RegistryValidationException(ERR_UNKNOWN_ENTITY, "unknown tier: " + tierName);
        }
        entityTier.put(entityId, tierName);
    }

    public Tier tier(String name) {
        Tier tier = tiers.get(name);
        if (tier == null) {
            throw new RegistryValidationException(ERR_UNKNOWN_ENTITY, "unknown tier: " + name);
        }
        return tier;
    }

    public double resolve(String entityId, Double runtimeMultiplier) {
        String tierName = entityTier.get(entityId);
        if (tierName == null) {
            throw new RegistryValidationException(ERR_UNKNOWN_ENTITY, "unknown entity: " + entityId);
        }
        return resolveTier(tierName, runtimeMultiplier);
    }

    public double resolveTier(String tierName, Double runtimeMultiplier) {
        Tier tier = tier(tierName);
        if (runtimeMultiplier == null) {
            throw new RegistryValidationException(ERR_NULL_MULTIPLIER, "runtime_multiplier is null");
        }
        double m = runtimeMultiplier;
        if (Double.isNaN(m) || Double.isInfinite(m)) {
            throw new RegistryValidationException(ERR_NON_FINITE_MULTIPLIER, "runtime_multiplier is not finite: " + m);
        }
        if (m < 0.0) {
            throw new RegistryValidationException(ERR_NEGATIVE_MULTIPLIER, "runtime_multiplier is negative: " + m);
        }
        double effective = Math.min(tier.maxWeight(), tier.baseWeight() * m);
        if (tier.hardCeiling()) {
            effective = Math.min(effective, tier.maxWeight());
        }
        return effective;
    }

    /**
     * Ranks entities by effective weight, descending. Consumers must use this
     * method rather than recomputing weights independently.
     */
    public List<RankedEntity> rank(Double runtimeMultiplier) {
        List<RankedEntity> ranked = new ArrayList<>();
        for (Map.Entry<String, String> entry : entityTier.entrySet()) {
            double weight = resolveTier(entry.getValue(), runtimeMultiplier);
            ranked.add(new RankedEntity(entry.getKey(), entry.getValue(), weight));
        }
        ranked.sort(Comparator.comparingDouble(RankedEntity::effectiveWeight).reversed()
                .thenComparing(RankedEntity::entityId));
        return ranked;
    }

    public record Tier(String name, double baseWeight, double maxWeight, boolean hardCeiling) {
    }

    public record RankedEntity(String entityId, String tier, double effectiveWeight) {
    }

    public static final class RegistryValidationException extends RuntimeException {
        private final String code;

        public RegistryValidationException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
