package com.eneik.factory.weights;

/**
 * Raised when a caller asks for a tier identifier that is not part of the
 * three-tier hierarchy. Carries the offending identifier so the transport layer
 * can render a 400-range, contract-conformant error without leaking internals.
 */
public class UnknownTierException extends RuntimeException {

    private final String requestedTier;

    public UnknownTierException(String requestedTier) {
        super("Unknown weight tier: " + requestedTier);
        this.requestedTier = requestedTier;
    }

    public String requestedTier() {
        return requestedTier;
    }
}
