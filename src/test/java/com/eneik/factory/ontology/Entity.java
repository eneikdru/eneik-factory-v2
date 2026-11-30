package com.eneik.factory.ontology;

import java.util.Objects;

/** A registry entity with a fixed tier and a stable identifier. */
public final class Entity {

    private final String id;
    private final Tier tier;

    public Entity(String id, Tier tier) {
        this.id = Objects.requireNonNull(id, "id");
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public String id() {
        return id;
    }

    public Tier tier() {
        return tier;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Entity)) {
            return false;
        }
        Entity that = (Entity) other;
        return id.equals(that.id) && tier == that.tier;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, tier);
    }

    @Override
    public String toString() {
        return "Entity{" + id + ", " + tier + '}';
    }
}
