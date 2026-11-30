package com.eneik.registry;

import java.util.Objects;

/** Raw entity registration input: an entity code and the tier it claims. */
public final class EntityDefinition {

    private final String entityCode;
    private final String tierCode;

    public EntityDefinition(String entityCode, String tierCode) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tierCode = Objects.requireNonNull(tierCode, "tierCode");
    }

    public String entityCode() {
        return entityCode;
    }

    public String tierCode() {
        return tierCode;
    }
}
