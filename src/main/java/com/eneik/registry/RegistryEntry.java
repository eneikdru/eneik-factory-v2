package com.eneik.registry;

import java.util.Objects;

/**
 * A single coded entity in the registry.
 *
 * <p>Rigid designation (BARCAN-TAG-02): {@code code} is the only identity of an entity.
 * There is deliberately no real-name field on this type, and none may be added: the
 * absence of the field is what makes the leak guarantee structural rather than a
 * filtering step that could be forgotten.
 */
public final class RegistryEntry {

    private final String code;
    private final String slot;
    private final String kind;
    private final double baseWeight;
    private final double maxWeight;

    public RegistryEntry(String code, String slot, String kind, double baseWeight, double maxWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    public String kind() {
        return kind;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight under a runtime multiplier, clamped to the entry's ceiling.
     *
     * <p>effective_weight = min(max_weight, base_weight * runtime_multiplier).
     * The clamp is applied here, at the single point of computation, so no caller can
     * obtain an unclamped value.
     */
    public double effectiveWeight(double runtimeMultiplier) {
        if (runtimeMultiplier < 0.0d) {
            throw new IllegalArgumentException("runtimeMultiplier must be non-negative");
        }
        return Math.min(maxWeight, baseWeight * runtimeMultiplier);
    }
}
