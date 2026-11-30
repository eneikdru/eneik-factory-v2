package com.example.registry;

/**
 * Deterministic validation failure raised while loading the weight model.
 * The message names only the entity code (or the tier code for tier-table
 * contradictions) so no internal values leak into the error surface.
 */
public final class WeightModelException extends RuntimeException {

    private final String subjectCode;

    public WeightModelException(String subjectCode, String reason) {
        super("invalid weight model entry: " + subjectCode + " (" + reason + ")");
        this.subjectCode = subjectCode;
    }

    public String subjectCode() {
        return subjectCode;
    }
}
