package com.eneik.factory.weight;

/**
 * Deterministic, coded validation failure raised by the effective-weight resolver.
 *
 * <p>Every instance carries a stable {@link #getCode() code} so callers and tests can
 * assert on the failure class without parsing free-form messages. The code is a rigid
 * designator: one code, one meaning, across every module and environment.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable code for a multiplier that is not a finite number (NaN or infinite). */
    public static final String CODE_NON_FINITE_MULTIPLIER = "WEIGHT_MULTIPLIER_NON_FINITE";

    /** Stable code for a multiplier that is negative. */
    public static final String CODE_NEGATIVE_MULTIPLIER = "WEIGHT_MULTIPLIER_NEGATIVE";

    /** Stable code for a base weight that is not a finite number. */
    public static final String CODE_NON_FINITE_BASE = "WEIGHT_BASE_NON_FINITE";

    /** Stable code for a base weight that is negative. */
    public static final String CODE_NEGATIVE_BASE = "WEIGHT_BASE_NEGATIVE";

    /** Stable code for a cap that is not a finite number. */
    public static final String CODE_NON_FINITE_CAP = "WEIGHT_CAP_NON_FINITE";

    /** Stable code for a cap that is negative. */
    public static final String CODE_NEGATIVE_CAP = "WEIGHT_CAP_NEGATIVE";

    private final String code;
    private final String field;

    public WeightValidationException(String code, String field, String message) {
        super(message);
        this.code = code;
        this.field = field;
    }

    public WeightValidationException(String code, String field, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.field = field;
    }

    public String getCode() {
        return code;
    }

    public String getField() {
        return field;
    }
}
