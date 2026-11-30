package com.example.registry;

/**
 * Machine-readable registry error codes.
 *
 * <p>Every code is deliberately name-free: an error may identify a code (ENT-xxx),
 * a slot (SLOT-xx) or a file offset, but never a real entity name. This is the
 * blind-leak invariant of the ontology catalogue (EWO-01).
 */
public enum RegistryError {

    /** A catalogue entry has no code field at all. */
    MISSING_CODE,

    /** Two catalogue entries carry the same code. */
    DUPLICATE_CODE,

    /** A coded field (code or slot) contains free text instead of a coded token. */
    FREE_TEXT_IN_CODED_FIELD,

    /** A code does not match the ENT-xxx shape. */
    MALFORMED_CODE,

    /** A slot does not match the SLOT-xx shape or is outside SLOT-00..SLOT-12. */
    MALFORMED_SLOT,

    /** A weight is missing, non-numeric, or outside its tier bounds. */
    INVALID_WEIGHT,

    /** The catalogue file could not be read or parsed as JSON. */
    UNREADABLE_CATALOGUE
}
