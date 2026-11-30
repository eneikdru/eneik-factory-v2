package com.eneik.factory.weights;

/**
 * The three-tier weight hierarchy.
 *
 * <p>Rigid designator (BARCAN-TAG-02): each constant fixes one meaning for the
 * whole system. T3 (modern entities) outranks T2 (transitional) which outranks
 * T1 (classical floor). Base weights and hard ceilings are part of the
 * contract and must not be redefined elsewhere.</p>
 */
public enum Tier {

    T1(1.0d, 1.5d),
    T2(2.5d, 4.0d),
    T3(5.0d, 8.0d);

    private final double baseWeight;
    private final double ceiling;

    Tier(double baseWeight, double ceiling) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceiling() {
        return ceiling;
    }

    /**
     * Resolves a tier from its wire name. Case-insensitive on input, but the
     * canonical name is the enum constant name.
     *
     * @throws UnknownTierException when the name does not designate a tier
     */
    public static Tier fromWireName(String wireName) {
        if (wireName == null || wireName.isBlank()) {
            throw new UnknownTierException(String.valueOf(wireName));
        }
        for (Tier tier : values()) {
            if (tier.name().equalsIgnoreCase(wireName.trim())) {
                return tier;
            }
        }
        throw new UnknownTierException(wireName);
    }
}
