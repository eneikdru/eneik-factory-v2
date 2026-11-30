package com.eneik.factory.registry;

/**
 * Test-scope tier label used by the falsification suite.
 *
 * <p>This is a test fixture, not production code. It exists so the falsification test can
 * assert that an unknown tier label is rejected rather than silently defaulted. It is
 * deliberately minimal: only the three known labels are accepted.
 */
public enum Tier {
    T1,
    T2,
    T3;

    /**
     * Resolves a tier label, rejecting anything that is not T1/T2/T3.
     *
     * @param label the raw label from a catalogue
     * @return the matching tier
     * @throws IllegalArgumentException if the label is unknown
     */
    public static Tier fromLabel(String label) {
        if (label == null) {
            throw new IllegalArgumentException("tier label must not be null");
        }
        for (Tier tier : values()) {
            if (tier.name().equals(label)) {
                return tier;
            }
        }
        throw new IllegalArgumentException("unknown tier label: " + label);
    }
}
