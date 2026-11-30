package com.eneik.factory.ontology;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Reference implementation of the weighted entity resolution contract:
 *
 * <pre>effective_weight = min(max_weight, base_weight * runtime_multiplier)</pre>
 *
 * <p>Contract points that the falsification suite pins down:
 * <ul>
 *   <li>the tier ceiling is applied <em>after</em> multiplication, so no
 *       multiplier can lift a T1 entity above 1.5;</li>
 *   <li>a multiplier that is null, NaN, infinite or negative is rejected with a
 *       coded {@link WeightValidationException} rather than coerced;</li>
 *   <li>ranking is computed once, here, and consumers read the returned order
 *       instead of recomputing weights.</li>
 * </ul>
 */
public final class WeightedEntityResolver {

    /** Resolves the effective weight of a single entity under a multiplier. */
    public double effectiveWeight(Entity entity, Double runtimeMultiplier) {
        if (entity == null) {
            throw new IllegalArgumentException("entity must not be null");
        }
        double multiplier = validate(runtimeMultiplier);
        Tier tier = entity.tier();
        double raw = tier.baseWeight() * multiplier;
        return Math.min(tier.maxWeight(), raw);
    }

    /**
     * Ranks entities by effective weight, descending, ties broken by id so the
     * order is total and deterministic.
     */
    public List<Entity> rank(List<Entity> entities, Double runtimeMultiplier) {
        if (entities == null) {
            throw new IllegalArgumentException("entities must not be null");
        }
        double multiplier = validate(runtimeMultiplier);
        List<Entity> ordered = new ArrayList<>(entities);
        ordered.sort(Comparator
                .comparingDouble((Entity e) -> effectiveWeight(e, multiplier))
                .reversed()
                .thenComparing(Entity::id));
        return List.copyOf(ordered);
    }

    private static double validate(Double runtimeMultiplier) {
        if (runtimeMultiplier == null) {
            throw new WeightValidationException(
                    WeightValidationException.CODE_NULL_MULTIPLIER,
                    "runtime multiplier must not be null");
        }
        double value = runtimeMultiplier;
        if (Double.isNaN(value)) {
            throw new WeightValidationException(
                    WeightValidationException.CODE_NAN_MULTIPLIER,
                    "runtime multiplier must not be NaN");
        }
        if (Double.isInfinite(value)) {
            throw new WeightValidationException(
                    WeightValidationException.CODE_INFINITE_MULTIPLIER,
                    "runtime multiplier must be finite");
        }
        if (value < 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.CODE_NEGATIVE_MULTIPLIER,
                    "runtime multiplier must not be negative: " + value);
        }
        return value;
    }
}
