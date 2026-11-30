package com.eneik.factory.weights;

/**
 * Three-tier weight hierarchy (rigid designators).
 *
 * <p>T3 (modern) has decisive priority over T2 (transitional), which has priority over
 * T1 (classical floor). The designator string is the single, stable external name of the tier.
 */
public enum Tier {

    T1("T1", 1.0, 1.5),
    T2("T2", 2.5, 4.0),
    T3("T3", 5.0, 8.0);

    private final String designator;
    private final double baseWeight;
    private final double ceilingWeight;

    Tier(String designator, double baseWeight, double ceilingWeight) {
        this.designator = designator;
        this.baseWeight = baseWeight;
        this.ceilingWeight = ceilingWeight;
    }

    public String designator() {
        return designator;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceilingWeight() {
        return ceilingWeight;
    }

    /**
     * Resolves a tier by its rigid designator.
     *
     * @throws UnknownTierException if the designator does not name a known tier
     */
    public static Tier fromDesignator(String designator) {
        if (designator == null) {
            throw new UnknownTierException(null);
        }
        for (Tier tier : values()) {
            if (tier.designator.equals(designator)) {
                return tier;
            }
        }
        throw new UnknownTierException(designator);
    }
}
