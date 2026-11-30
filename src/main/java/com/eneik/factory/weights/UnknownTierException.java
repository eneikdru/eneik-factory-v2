package com.eneik.factory.weights;

/**
 * Raised when a caller requests a tier that is not part of the weight model.
 *
 * <p>Maps to a 400-range contract-conformant error at the API boundary.
 */
public class UnknownTierException extends RuntimeException {

    private final String tierCode;

    public UnknownTierException(String tierCode) {
        super("Unknown tier: " + tierCode);
        this.tierCode = tierCode;
    }

    public String getTierCode() {
        return tierCode;
    }
}
