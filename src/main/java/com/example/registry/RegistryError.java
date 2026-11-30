package com.example.registry;

/**
 * Machine-readable ingestion error codes.
 *
 * <p>Every code names only a coded identifier (ENT-xxx / SLOT-xx) or a file offset.
 * A real entity name must never appear in an error payload.
 */
public enum RegistryError {

    MISSING_CODE("missing_code"),
    DUPLICATE_CODE("duplicate_code"),
    INVALID_CODE_FORMAT("invalid_code_format"),
    MISSING_SLOT("missing_slot"),
    INVALID_SLOT_FORMAT("invalid_slot_format"),
    FREE_TEXT_IN_CODED_FIELD("free_text_in_coded_field"),
    INVALID_WEIGHT("invalid_weight"),
    MALFORMED_CATALOGUE("malformed_catalogue");

    private final String wireName;

    RegistryError(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
