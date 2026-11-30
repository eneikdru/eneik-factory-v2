package com.eneik.factory.registry;

import java.util.Locale;

/**
 * Weight tier of a coded entity.
 *
 * <p>Only the three declared tiers exist. Any other code is malformed and must be
 * rejected at the registry boundary rather than silently coerced.
 */
public enum Tier {
    T1,
    T2,
    T3;

    /**
     * Resolves a tier from its catalogue code.
     *
     * @param code raw catalogue code, may be null or blank
     * @return the matching tier
     * @throws IllegalArgumentException when the code is null, blank, or unknown
     */
    public static Tier fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("tier code must not be blank");
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (Tier tier : values()) {
            if (tier.name().equals(normalized)) {
                return tier;
            }
        }
        throw new IllegalArgumentException("unknown tier code: " + code);
    }
}
