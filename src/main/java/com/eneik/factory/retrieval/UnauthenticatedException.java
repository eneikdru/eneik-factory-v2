package com.eneik.factory.retrieval;

/**
 * Raised when a caller presents no usable credentials. Mapped to a 401-range
 * response before any run data is read.
 */
public class UnauthenticatedException extends RuntimeException {

    public UnauthenticatedException() {
        super("authentication required");
    }
}
