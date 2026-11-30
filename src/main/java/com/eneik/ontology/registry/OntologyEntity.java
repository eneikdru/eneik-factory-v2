package com.eneik.ontology.registry;

import java.util.Objects;

/**
 * A single coded ontology entity.
 *
 * <p>Only the coded identity is persisted: the {@code code} (ENT-xxx) and the
 * {@code slot} (SLOT-xx). The human-readable name from the source catalogue is
 * deliberately NOT part of this model, so it can never be stored or leaked by
 * downstream lookups.
 */
public final class OntologyEntity {

    private final String code;
    private final String slot;
    private final double baseWeight;
    private final double maxWeight;

    public OntologyEntity(String code, String slot, double baseWeight, double maxWeight) {
        this.code = requireCoded(code, "code");
        this.slot = requireCoded(slot, "slot");
        if (!(baseWeight > 0.0d) || Double.isNaN(baseWeight) || Double.isInfinite(baseWeight)) {
            throw new IllegalArgumentException("baseWeight must be a finite positive number");
        }
        if (!(maxWeight > 0.0d) || Double.isNaN(maxWeight) || Double.isInfinite(maxWeight)) {
            throw new IllegalArgumentException("maxWeight must be a finite positive number");
        }
        if (maxWeight < baseWeight) {
            throw new IllegalArgumentException("maxWeight must be >= baseWeight");
        }
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    private static String requireCoded(String value, String field) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-';
            if (!ok) {
                // Never echo the offending value: it may contain a real name.
                throw new IllegalArgumentException(field + " must be an uppercase coded token");
            }
        }
        return value;
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight under a runtime multiplier, clamped to the entity ceiling.
     * Deterministic and side-effect free.
     */
    public double effectiveWeight(double runtimeMultiplier) {
        if (Double.isNaN(runtimeMultiplier) || runtimeMultiplier < 0.0d) {
            throw new IllegalArgumentException("runtimeMultiplier must be a finite non-negative number");
        }
        double scaled = baseWeight * runtimeMultiplier;
        return Math.min(maxWeight, scaled);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof OntologyEntity)) {
            return false;
        }
        OntologyEntity other = (OntologyEntity) o;
        return code.equals(other.code)
                && slot.equals(other.slot)
                && Double.compare(baseWeight, other.baseWeight) == 0
                && Double.compare(maxWeight, other.maxWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, baseWeight, maxWeight);
    }

    @Override
    public String toString() {
        return "OntologyEntity{" + code + "@" + slot + "}";
    }
}
