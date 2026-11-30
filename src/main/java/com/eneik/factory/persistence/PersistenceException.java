package com.eneik.factory.persistence;

/** Unchecked wrapper for persistence failures. */
public class PersistenceException extends RuntimeException {

    public PersistenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
