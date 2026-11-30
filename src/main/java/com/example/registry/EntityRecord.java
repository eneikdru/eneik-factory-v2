package com.example.registry;

import java.util.Objects;

/**
 * Coded metadata for a single registry entity.
 *
 * <p>Deliberately contains no real-name field: the backend contract is code-only, so no response
 * body can carry a real name.
 */
public record EntityRecord(String code, String slot, String tier, double effectiveWeight) {

    public EntityRecord {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(tier, "tier");
    }
}
