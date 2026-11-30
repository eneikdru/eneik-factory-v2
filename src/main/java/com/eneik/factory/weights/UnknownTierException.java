package com.eneik.factory.weights;

/**
 * Raised when a caller asks the effective-weight read model for a tier that does not exist.
 *
 * <p>This is a client error, not a server fault: the API layer maps it to a 400-range
 * response that conforms to the effective-weights contract.
 */
public class UnknownTierException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String requestedTier;

    public UnknownTierException(String requestedTier) {
        super("Unknown tier: " + (requestedTier == null ? "<null>" : requestedTier)
                + "; expected one of T1, T2, T3");
        this.requestedTier = requestedTier;
    }

    /** The raw value the caller supplied, preserved verbatim for the error payload. */
    public String getRequestedTier() {
        return requestedTier;
    }
}
