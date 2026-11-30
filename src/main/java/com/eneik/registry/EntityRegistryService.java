package com.eneik.registry;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads ontology entities against the single tier table. Every registered
 * entity carries its tier, base weight and maximum weight taken from that
 * table; nothing is hard-coded here.
 */
public final class EntityRegistryService {

    private final WeightTierTable tierTable;
    private final Map<String, RegisteredEntity> entities;

    private EntityRegistryService(WeightTierTable tierTable, Map<String, RegisteredEntity> entities) {
        this.tierTable = tierTable;
        this.entities = entities;
    }

    /**
     * Ingests raw entity declarations (code + tier) and resolves weights from
     * the tier table. Fails deterministically, naming the entity code only.
     */
    public static EntityRegistryService load(WeightTierTable tierTable,
                                             Collection<EntityDeclaration> declarations) {
        tierTable.validateAtStartup();
        Map<String, RegisteredEntity> resolved = new LinkedHashMap<>();
        for (EntityDeclaration decl : declarations) {
            String code = decl.entityCode();
            if (code == null || code.isBlank()) {
                throw new RegistryValidationException(String.valueOf(code), "blank entity code");
            }
            if (!tierTable.contains(decl.tierCode())) {
                throw new RegistryValidationException(code, "unknown tier");
            }
            WeightTier tier = tierTable.require(decl.tierCode());
            BigDecimal base = decl.baseWeight() != null ? decl.baseWeight() : tier.baseWeight();
            BigDecimal max = decl.maxWeight() != null ? decl.maxWeight() : tier.maxWeight();
            if (base.compareTo(max) > 0) {
                throw new RegistryValidationException(code, "base weight above maximum");
            }
            resolved.put(code, new RegisteredEntity(code, tier.tierCode(), base, max));
        }
        return new EntityRegistryService(tierTable, resolved);
    }

    public RegisteredEntity require(String entityCode) {
        RegisteredEntity entity = entities.get(entityCode);
        if (entity == null) {
            throw new RegistryValidationException(entityCode, "not registered");
        }
        return entity;
    }

    public List<RegisteredEntity> all() {
        return Collections.unmodifiableList(new ArrayList<>(entities.values()));
    }

    public WeightTierTable tierTable() {
        return tierTable;
    }

    /** Raw declaration as read from the registry data set. */
    public static final class EntityDeclaration {
        private final String entityCode;
        private final String tierCode;
        private final BigDecimal baseWeight;
        private final BigDecimal maxWeight;

        public EntityDeclaration(String entityCode, String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
            this.entityCode = entityCode;
            this.tierCode = tierCode;
            this.baseWeight = baseWeight;
            this.maxWeight = maxWeight;
        }

        public String entityCode() {
            return entityCode;
        }

        public String tierCode() {
            return tierCode;
        }

        public BigDecimal baseWeight() {
            return baseWeight;
        }

        public BigDecimal maxWeight() {
            return maxWeight;
        }
    }
}
