package com.eneik.registry;

/**
 * Coded registry lookup failure.
 *
 * <p>Carries only a coded identifier and an HTTP status; never a stack trace payload or file
 * content that could leak a real name.
 */
public class RegistryException extends RuntimeException {

    private final String errorCode;
    private final int httpStatus;

    public RegistryException(String errorCode, int httpStatus) {
        super(errorCode);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
