package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight input is not usable.
 *
 * <p>This is deliberately a checked-style, explicit signal: invalid input is
 * never silently clamped and never persisted.
 *
 * <p>Each instance carries a stable {@link #code()} so callers and tests can
 * assert on a deterministic, machine-readable reason instead of a message.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Stable code: the tier argument was null. */
    public static final String CODE_TIER_NULL = "WEIGHT_TIER_NULL";

    /** Stable code: the multiplier argument was null. */
    public static final String CODE_MULTIPLIER_NULL = "WEIGHT_MULTIPLIER_NULL";

    /** Stable code: the multiplier was NaN or infinite. */
    public static final String CODE_MULTIPLIER_NOT_FINITE = "WEIGHT_MULTIPLIER_NOT_FINITE";

    /** Stable code: the multiplier was negative. */
    public static final String CODE_MULTIPLIER_NEGATIVE = "WEIGHT_MULTIPLIER_NEGATIVE";

    private final String field;
    private final String code;

    public WeightValidationException(String field, String message) {
        this(field, message, "WEIGHT_INVALID_" + field.toUpperCase(java.util.Locale.ROOT));
    }

    public WeightValidationException(String field, String message, String code) {
        super(message);
        this.field = field;
        this.code = code;
    }

    public String field() {
        return field;
    }

    public String code() {
        return code;
    }
}
