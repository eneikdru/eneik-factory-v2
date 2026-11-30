package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads entity weight metadata from the single tier table.
 *
 * <p>Ingestion fails deterministically, naming only the offending entity code,
 * when an entity declares an unknown tier or a base weight above its own
 * maximum.
 */
public final class EntityRegistryLoader {

    private final TierWeightTable tierTable;

    public EntityRegistryLoader(TierWeightTable tierTable) {
        this.tierTable = Objects.requireNonNull(tierTable, "tierTable must not be null");
    }

    /**
     * Loads entities from a raw mapping of entity code to declared tier.
     * Base and maximum weights are taken from the tier table, never from the
     * entity declaration.
     */
    public List<RegisteredEntity> load(Map<String, String> entityTiers) {
        Objects.requireNonNull(entityTiers, "entityTiers must not be null");
        List<RegisteredEntity> result = new ArrayList<>(entityTiers.size());
        for (Map.Entry<String, String> entry : entityTiers.entrySet()) {
            String code = entry.getKey();
            String tier = entry.getValue();
            if (tier == null || !tierTable.contains(tier)) {
                throw new EntityIngestionException(code);
            }
            TierWeight weight = tierTable.require(tier);
            if (weight.baseWeight() > weight.maxWeight()) {
                throw new EntityIngestionException(code);
            }
            result.add(new RegisteredEntity(
                    code, tier, weight.baseWeight(), weight.maxWeight()));
        }
        return Collections.unmodifiableList(result);
    }
}
