package com.eneik.factory.weights;

/**
 * Raised when a request names a tier that does not exist.
 *
 * <p>Contract: this maps to a 400-range client error at the API boundary. It is
 * deliberately not a 500 — an unknown tier is a malformed request, not a
 * server fault.</p>
 */
public class UnknownTierException extends RuntimeException {

    private final String requestedTier;

    public UnknownTierException(String requestedTier) {
        super("Unknown tier: " + requestedTier);
        this.requestedTier = requestedTier;
    }

    public String requestedTier() {
        return requestedTier;
    }
}
