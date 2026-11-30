package com.eneik.factory.measurement;

/** Unchecked wrapper for measurement evidence persistence failures. */
public class MeasurementEvidenceException extends RuntimeException {

    public MeasurementEvidenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
