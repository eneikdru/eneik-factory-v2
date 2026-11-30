package com.eneik.registry;

import java.util.Objects;

/**
 * Coded registry failure.
 *
 * <p>The exception message is exactly the coded identifier from {@link RegistryErrorCode}. It never
 * embeds the offending input verbatim beyond the code itself, so a malformed or hostile input
 * cannot smuggle a real name into a log line or an error response.
 */
public final class RegistryException extends RuntimeException {

    private final RegistryErrorCode errorCode;
    private final String requestedCode;

    public RegistryException(RegistryErrorCode errorCode, String requestedCode) {
        super(Objects.requireNonNull(errorCode, "errorCode").identifier());
        this.errorCode = errorCode;
        this.requestedCode = requestedCode;
    }

    public RegistryErrorCode errorCode() {
        return errorCode;
    }

    /**
     * The code that was rejected. Callers must not echo this into a response body without
     * re-validating it; it is exposed for logging and diagnostics only.
     */
    public String requestedCode() {
        return requestedCode;
    }
}
