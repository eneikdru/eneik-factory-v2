package com.eneik.factory.weights;

import java.util.Locale;
import java.util.Optional;

/**
 * Rigid tier designator for the effective-weight read model.
 *
 * <p>One identifier, one meaning: the wire value of a tier is exactly its enum name in
 * upper case ({@code T1}, {@code T2}, {@code T3}). Parsing is strict and case-insensitive
 * only at the boundary; an unrecognised value is never coerced into a default tier.
 */
public enum Tier {
    T1,
    T2,
    T3;

    /**
     * Resolves a wire value to a tier without throwing.
     *
     * @param raw the raw wire value, may be {@code null}
     * @return the matching tier, or empty when the value is null, blank or unknown
     */
    public static Optional<Tier> fromWireValue(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String normalised = raw.trim().toUpperCase(Locale.ROOT);
        if (normalised.isEmpty()) {
            return Optional.empty();
        }
        for (Tier tier : values()) {
            if (tier.name().equals(normalised)) {
                return Optional.of(tier);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves a wire value to a tier, rejecting unknown values.
     *
     * @param raw the raw wire value
     * @return the matching tier
     * @throws UnknownTierException when the value is null, blank or not a known tier
     */
    public static Tier requireWireValue(String raw) {
        return fromWireValue(raw).orElseThrow(() -> new UnknownTierException(raw));
    }

    /** The canonical wire value for this tier. */
    public String wireValue() {
        return name();
    }
}
