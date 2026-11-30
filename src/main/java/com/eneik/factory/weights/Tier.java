package com.eneik.factory.weights;

/**
 * The three weight tiers of the production system.
 *
 * <p>Rigid designators (BARCAN-TAG-02): the code string is the stable
 * external identifier and must not be renamed without versioning the
 * API contract.
 */
public enum Tier {

    T1("T1"),
    T2("T2"),
    T3("T3");

    private final String code;

    Tier(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * Resolves a tier by its external code.
     *
     * @throws UnknownTierException if the code does not designate a known tier
     */
    public static Tier fromCode(String code) {
        if (code == null) {
            throw new UnknownTierException(null);
        }
        for (Tier tier : values()) {
            if (tier.code.equals(code)) {
                return tier;
            }
        }
        throw new UnknownTierException(code);
    }
}
