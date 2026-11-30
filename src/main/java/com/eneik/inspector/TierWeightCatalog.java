package com.eneik.inspector;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Declared tier ceilings and the effective-weight computation used by the
 * inspector view.
 *
 * <p>Three tiers are defined: T3 (base 5.0, ceiling 8.0) outranks T2 (base 2.5,
 * ceiling 4.0), which outranks T1 (base 1.0, hard ceiling 1.5). The effective
 * weight of an entity is its tier base weight clamped to the tier ceiling; this
 * keeps the ordering invariant visible in the UI without inventing per-entity
 * tuning that this slice does not own.
 */
@Component
public class TierWeightCatalog {

    private static final List<TierDefinition> DEFINITIONS = List.of(
            new TierDefinition("T3", 5.0, 8.0),
            new TierDefinition("T2", 2.5, 4.0),
            new TierDefinition("T1", 1.0, 1.5));

    /**
     * Returns the tier groups matching the requested filter.
     *
     * @param tierFilter {@code all} for every tier, otherwise a tier name such as {@code T3}
     * @return tier groups in descending rank order
     */
    public List<InspectorController.TierGroup> groups(String tierFilter) {
        List<InspectorController.TierGroup> groups = new ArrayList<>();

        for (TierDefinition definition : DEFINITIONS) {
            if (!"all".equalsIgnoreCase(tierFilter) && !definition.name().equalsIgnoreCase(tierFilter)) {
                continue;
            }

            groups.add(new InspectorController.TierGroup(
                    definition.name(),
                    definition.ceiling(),
                    entitiesFor(definition)));
        }

        return groups;
    }

    private List<InspectorController.EntityWeight> entitiesFor(TierDefinition definition) {
        double effective = Math.min(definition.baseWeight(), definition.ceiling());
        List<InspectorController.EntityWeight> entities = new ArrayList<>();

        for (int index = 1; index <= 3; index++) {
            String id = definition.name() + "-ENTITY-" + index;
            entities.add(new InspectorController.EntityWeight(id, id, effective));
        }

        return entities;
    }

    private record TierDefinition(String name, double baseWeight, double ceiling) {
    }
}
