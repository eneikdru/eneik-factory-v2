package com.eneik.factory.weights;

/**
 * The three-tier weight hierarchy (rigid designators, BARCAN-TAG-02).
 *
 * <p>One identifier, one meaning across the whole system:
 * <ul>
 *   <li>{@link #T1} — classical floor, base weight 1.0, hard ceiling 1.5</li>
 *   <li>{@link #T2} — transitional layer, base weight 2.5, ceiling 4.0</li>
 *   <li>{@link #T3} — modern entities, base weight 5.0, ceiling 8.0</li>
 * </ul>
 */
public enum Tier {

    T1("T1", 1.0d, 1.5d),
    T2("T2", 2.5d, 4.0d),
    T3("T3", 5.0d, 8.0d);

    private final String code;
    private final double baseWeight;
    private final double ceilingWeight;

    Tier(String code, double baseWeight, double ceilingWeight) {
        this.code = code;
        this.baseWeight = baseWeight;
        this.ceilingWeight = ceilingWeight;
    }

    public String code() {
        return code;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceilingWeight() {
        return ceilingWeight;
    }

    /**
     * Resolves a raw tier designator to its enum constant.
     *
     * @param code raw designator (case-insensitive, surrounding whitespace tolerated)
     * @return the matching tier
     * @throws UnknownTierException when the designator is null, blank, or not a known tier
     */
    public static Tier fromCode(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new UnknownTierException(code);
        }
        String normalized = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (Tier tier : values()) {
            if (tier.code.equals(normalized)) {
                return tier;
            }
        }
        throw new UnknownTierException(code);
    }
}
