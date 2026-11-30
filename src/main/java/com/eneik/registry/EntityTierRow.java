package com.eneik.registry;

import java.util.Objects;

/** A raw registry row: an entity code bound to a tier code. */
public final class EntityTierRow {

    private final String entityCode;
    private final String tierCode;

    public EntityTierRow(String entityCode, String tierCode) {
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
