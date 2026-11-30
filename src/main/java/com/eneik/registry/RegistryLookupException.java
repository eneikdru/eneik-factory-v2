package com.eneik.registry;

/**
 * Coded lookup failure. Carries only a stable error identifier so that no stack
 * trace or file content can leak a real name to the caller.
 */
public final class RegistryLookupException extends RuntimeException {

    public static final String UNKNOWN_CODE = "REGISTRY_UNKNOWN_CODE";
    public static final String MALFORMED_CODE = "REGISTRY_MALFORMED_CODE";
    public static final String UNKNOWN_SLOT = "REGISTRY_UNKNOWN_SLOT";
    public static final String MALFORMED_SLOT = "REGISTRY_MALFORMED_SLOT";

    private final String errorCode;

    public RegistryLookupException(String errorCode) {
        super(errorCode);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
