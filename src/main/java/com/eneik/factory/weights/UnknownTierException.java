package com.eneik.factory.weights;

/**
 * Raised when a request names a tier that does not exist.
 * Maps to a 400-range contract-conformant error at the API boundary.
 */
public class UnknownTierException extends RuntimeException {

    private final String tierCode;

    public UnknownTierException(String tierCode) {
        super("Unknown tier: " + tierCode);
        this.tierCode = tierCode;
    }

    public String tierCode() {
        return tierCode;
    }
}
