package com.eneik.factory.weight;

/**
 * Deterministic, coded error raised when a weight resolution input is rejected.
 *
 * <p>Every instance carries a stable {@link #getCode() code} so callers and tests can
 * assert on the failure reason without parsing free-form messages.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable code for a multiplier that is not a finite number (NaN or infinite). */
    public static final String CODE_MULTIPLIER_NOT_FINITE = "WEIGHT_MULTIPLIER_NOT_FINITE";

    /** Stable code for a multiplier that is negative. */
    public static final String CODE_MULTIPLIER_NEGATIVE = "WEIGHT_MULTIPLIER_NEGATIVE";

    /** Stable code for a base weight that is not a finite number. */
    public static final String CODE_BASE_NOT_FINITE = "WEIGHT_BASE_NOT_FINITE";

    /** Stable code for a base weight that is negative. */
    public static final String CODE_BASE_NEGATIVE = "WEIGHT_BASE_NEGATIVE";

    /** Stable code for a max weight that is not a finite number. */
    public static final String CODE_MAX_NOT_FINITE = "WEIGHT_MAX_NOT_FINITE";

    /** Stable code for a max weight that is negative. */
    public static final String CODE_MAX_NEGATIVE = "WEIGHT_MAX_NEGATIVE";

    private final String field;
    private final String code;

    public WeightValidationException(String field, String code, String message) {
        super(message);
        this.field = field;
        this.code = code;
    }

    public WeightValidationException(String field, String code, String message, Throwable cause) {
        super(message, cause);
        this.field = field;
        this.code = code;
    }

    /** The input field that failed validation (e.g. {@code "runtime_multiplier"}). */
    public String getField() {
        return field;
    }

    /** The stable machine-readable error code. */
    public String getCode() {
        return code;
    }
}
