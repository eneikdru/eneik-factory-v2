package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight computation is requested with
 * input that cannot produce a meaningful value (missing tier, missing or negative
 * multiplier, non-finite multiplier).
 *
 * <p>When this exception is thrown no value is produced, therefore no value can be
 * persisted by a caller that only persists the successful return value.
 */
public class InvalidWeightInputException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String field;

    public InvalidWeightInputException(String field, String message) {
        super(field + ": " + message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
