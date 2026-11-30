package com.eneik.registry;

/**
 * Coded failure raised by {@link CodedRegistryLookupService}.
 *
 * <p>The exception carries a stable machine-readable error identifier and an HTTP
 * status code. Its message is always the error identifier itself, so no stack
 * trace, file content or real name can be embedded in a serialized error body.</p>
 */
public final class RegistryLookupException extends RuntimeException {

    /** Malformed code or slot identifier supplied by the caller. */
    public static final String ERROR_MALFORMED_CODE = "REGISTRY_MALFORMED_CODE";

    /** Well-formed code that does not resolve to any known entity. */
    public static final String ERROR_UNKNOWN_CODE = "REGISTRY_UNKNOWN_CODE";

    /** Well-formed slot that does not resolve to any known slot. */
    public static final String ERROR_UNKNOWN_SLOT = "REGISTRY_UNKNOWN_SLOT";

    private final String errorId;
    private final int httpStatus;

    private RegistryLookupException(String errorId, int httpStatus) {
        super(errorId);
        this.errorId = errorId;
        this.httpStatus = httpStatus;
    }

    public static RegistryLookupException malformedCode() {
        return new RegistryLookupException(ERROR_MALFORMED_CODE, 400);
    }

    public static RegistryLookupException unknownCode() {
        return new RegistryLookupException(ERROR_UNKNOWN_CODE, 404);
    }

    public static RegistryLookupException unknownSlot() {
        return new RegistryLookupException(ERROR_UNKNOWN_SLOT, 404);
    }

    public String getErrorId() {
        return errorId;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
