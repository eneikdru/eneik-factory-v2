package com.example.registry;

/**
 * Machine-readable error codes for catalogue ingestion.
 * Messages must never contain real entity names.
 */
public enum RegistryError {
    MISSING_FILE,
    IO_FAILURE,
    INVALID_JSON,
    MISSING_CODE,
    INVALID_CODE,
    DUPLICATE_CODE,
    MISSING_SLOT,
    INVALID_SLOT
}
