package com.example.registry;

/**
 * Deterministic failure raised when the tier table or the entity registry
 * cannot be loaded into a consistent weight model.
 *
 * <p>The message names only the offending subject code (an entity code or a
 * tier code). It deliberately never embeds the conflicting numeric values, so
 * that the numeric tier constants remain in exactly one place: the tier table
 * itself.
 */
public class WeightModelException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String subjectCode;
    private final String reason;

    public WeightModelException(String subjectCode, String reason) {
        super(subjectCode + ": " + reason);
        this.subjectCode = subjectCode;
        this.reason = reason;
    }

    /** The entity code or tier code that failed validation. */
    public String subjectCode() {
        return subjectCode;
    }

    /** Short machine-stable reason, free of numeric weight values. */
    public String reason() {
        return reason;
    }
}
