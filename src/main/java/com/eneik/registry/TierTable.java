package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The single source of truth for tier weights.
 *
 * <p>These are the only numeric tier constants in the codebase. Every other
 * component must read them from here (or from the JSON registry that is
 * validated against this table at startup).</p>
 */
public final class TierTable {

    public static final String T1 = "T1";
    public static final String T2 = "T2";
    public static final String T3 = "T3";

    private static final Map<String, TierWeight> CANONICAL;

    static {
        Map<String, TierWeight> m = new LinkedHashMap<>();
        m.put(T1, new TierWeight(T1, 1.0d, 1.5d));
        m.put(T2, new TierWeight(T2, 2.5d, 4.0d));
        m.put(T3, new TierWeight(T3, 5.0d, 8.0d));
        CANONICAL = Collections.unmodifiableMap(m);
    }

    private TierTable() {
    }

    /** Returns the canonical, immutable tier table. */
    public static Map<String, TierWeight> canonical() {
        return CANONICAL;
    }

    /** Returns the canonical weight for a tier, or {@code null} if unknown. */
    public static TierWeight get(String tier) {
        return CANONICAL.get(tier);
    }

    /**
     * Validates a supplied tier table against the canonical one.
     *
     * @throws RegistryValidationException if any tier is missing, unknown, or
     *         carries weights that contradict the canonical values.
     */
    public static void validateAgainstCanonical(Map<String, TierWeight> supplied) {
        Objects.requireNonNull(supplied, "supplied tier table");
        for (Map.Entry<String, TierWeight> e : CANONICAL.entrySet()) {
            TierWeight actual = supplied.get(e.getKey());
            if (actual == null) {
                throw new RegistryValidationException(
                        "tier table is missing required tier " + e.getKey());
            }
            TierWeight expected = e.getValue();
            if (Double.compare(expected.baseWeight(), actual.baseWeight()) != 0
                    || Double.compare(expected.maxWeight(), actual.maxWeight()) != 0) {
                throw new RegistryValidationException(
                        "tier " + e.getKey() + " contradicts canonical weights: expected base="
                                + expected.baseWeight() + " max=" + expected.maxWeight()
                                + " but got base=" + actual.baseWeight()
                                + " max=" + actual.maxWeight());
            }
        }
        for (String tier : supplied.keySet()) {
            if (!CANONICAL.containsKey(tier)) {
                throw new RegistryValidationException("unknown tier in tier table: " + tier);
            }
        }
    }
}
