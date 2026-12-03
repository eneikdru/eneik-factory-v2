package com.eneik.inspector;

import com.eneik.factory.weight.EffectiveWeightCalculator;
import com.eneik.factory.weight.Tier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Declared tier ceilings and the effective-weight computation used by the
 * inspector view.
 *
 * <p>Delegates tier definitions and effective-weight calculation to
 * {@link Tier} and {@link EffectiveWeightCalculator} so no second weighting
 * formula or tier table exists.
 */
@Component
public class TierWeightCatalog {

    private static final List<Tier> RANKED_TIERS = List.of(Tier.T3, Tier.T2, Tier.T1);
    private static final double DEFAULT_MULTIPLIER = 1.0d;

    private final EffectiveWeightCalculator calculator;

    public TierWeightCatalog() {
        this(new EffectiveWeightCalculator());
    }

    @Autowired
    public TierWeightCatalog(EffectiveWeightCalculator calculator) {
        this.calculator = Objects.requireNonNull(calculator, "calculator");
    }

    /**
     * Returns the tier groups matching the requested filter.
     *
     * @param tierFilter {@code all} for every tier, otherwise a tier name such as {@code T3}
     * @return tier groups in descending rank order
     */
    public List<InspectorController.TierGroup> groups(String tierFilter) {
        List<InspectorController.TierGroup> groups = new ArrayList<>();

        for (Tier tier : RANKED_TIERS) {
            if (!"all".equalsIgnoreCase(tierFilter) && !tier.name().equalsIgnoreCase(tierFilter)) {
                continue;
            }

            groups.add(new InspectorController.TierGroup(
                    tier.name(),
                    tier.ceiling(),
                    entitiesFor(tier)));
        }

        return groups;
    }

    private List<InspectorController.EntityWeight> entitiesFor(Tier tier) {
        double effective = calculator.compute(tier, DEFAULT_MULTIPLIER);
        List<InspectorController.EntityWeight> entities = new ArrayList<>();

        for (int index = 1; index <= 3; index++) {
            String id = tier.name() + "-ENTITY-" + index;
            entities.add(new InspectorController.EntityWeight(id, id, effective));
        }

        return entities;
    }
}
