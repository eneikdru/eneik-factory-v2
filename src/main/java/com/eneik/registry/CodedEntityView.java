package com.eneik.registry;

import java.util.Objects;

/**
 * Coded metadata for a single entity, safe to serialize to a consumer.
 *
 * <p>Carries only coded identifiers and numeric weighting inputs. No real-name field exists on
 * this type, so a response body built from it cannot leak a real name.
 */
public final class CodedEntityView {

    private final String code;
    private final String slot;
    private final double baseWeight;
    private final double maxWeight;

    public CodedEntityView(String code, String slot, double baseWeight, double maxWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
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

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedEntityView)) {
            return false;
        }
        CodedEntityView that = (CodedEntityView) other;
        return Double.compare(baseWeight, that.baseWeight) == 0
                && Double.compare(maxWeight, that.maxWeight) == 0
                && code.equals(that.code)
                && slot.equals(that.slot);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, baseWeight, maxWeight);
    }

    @Override
    public String toString() {
        return "CodedEntityView{code='" + code + "', slot='" + slot + "'}";
    }
}
