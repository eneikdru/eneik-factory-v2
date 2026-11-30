package com.eneik.inspector;

/**
 * Raised when an unauthenticated caller reaches the retrieval inspection API.
 *
 * <p>Thrown before any store read, so no run data is loaded for such a caller.
 * Mapped to a 401-range contract-conformant response by the transport layer.
 */
public class UnauthenticatedCallerException extends RuntimeException {

    public UnauthenticatedCallerException() {
        super("unauthenticated caller");
    }
}
