package com.eneik.registry;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Loads registered entities against the single tier table.
 * Ingestion fails deterministically, naming the entity code only, when an entity
 * carries an unknown tier or a base weight above its own maximum.
 */
public final class EntityRegistry {

    private final Map<String, RegistryEntity> byCode;

    private EntityRegistry(Map<String, RegistryEntity> byCode) {
        this.byCode = Collections.unmodifiableMap(byCode);
    }

    public static EntityRegistry load(TierTable tierTable, Collection<EntityDefinition> definitions) {
        Objects.requireNonNull(tierTable, "tierTable");
        Objects.requireNonNull(definitions, "definitions");
        Map<String, RegistryEntity> byCode = new LinkedHashMap<>();
        for (EntityDefinition definition : definitions) {
            String code = definition.entityCode();
            if (!tierTable.contains(definition.tierCode())) {
                throw new RegistryValidationException(code, "unknown tier");
            }
            TierWeight tier = tierTable.require(definition.tierCode());
            if (tier.baseWeight().compareTo(tier.maxWeight()) > 0) {
                throw new RegistryValidationException(code, "base weight above maximum");
            }
            if (byCode.put(code, new RegistryEntity(code, tier)) != null) {
                throw new RegistryValidationException(code, "duplicate entity code");
            }
        }
        return new EntityRegistry(byCode);
    }

    public RegistryEntity require(String entityCode) {
        RegistryEntity entity = byCode.get(entityCode);
        if (entity == null) {
            throw new IllegalArgumentException("unknown entity: " + entityCode);
        }
        return entity;
    }

    public Collection<RegistryEntity> all() {
        return byCode.values();
    }

    public int size() {
        return byCode.size();
    }
}
