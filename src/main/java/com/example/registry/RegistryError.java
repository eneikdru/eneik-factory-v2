package com.example.registry;

/**
 * Machine-readable ingestion error codes.
 *
 * <p>Each constant names a distinct violation of the ontology catalogue
 * contract. Error payloads carry only a code or a file offset - never a real
 * name - so downstream tooling can branch on the enum without parsing prose.
 */
public enum RegistryError {
    EMPTY_CATALOGUE,
    MISSING_CODE,
    INVALID_CODE,
    MISSING_SLOT,
    INVALID_SLOT,
    DUPLICATE_CODE
}
