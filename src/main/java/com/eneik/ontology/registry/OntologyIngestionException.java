package com.eneik.ontology.registry;

/**
 * Machine-readable ingestion failure.
 *
 * <p>The message carries only a stable error kind plus either the offending
 * code or the file offset. It must never contain a real entity name.
 */
public final class OntologyIngestionException extends RuntimeException {

    public enum Kind {
        MISSING_CODE,
        DUPLICATE_CODE,
        FREE_TEXT_IN_CODED_FIELD,
        MISSING_SLOT,
        MALFORMED_ENTRY,
        INVALID_WEIGHT
    }

    private final Kind kind;
    private final String code;
    private final int offset;

    private OntologyIngestionException(Kind kind, String code, int offset, String detail) {
        super(kind.name() + (code != null ? " code=" + code : "") + (offset >= 0 ? " offset=" + offset : "") + (detail != null ? " " + detail : ""));
        this.kind = kind;
        this.code = code;
        this.offset = offset;
    }

    public static OntologyIngestionException ofCode(Kind kind, String code) {
        return new OntologyIngestionException(kind, code, -1, null);
    }

    public static OntologyIngestionException ofOffset(Kind kind, int offset) {
        return new OntologyIngestionException(kind, null, offset, null);
    }

    public static OntologyIngestionException ofOffset(Kind kind, int offset, String detail) {
        return new OntologyIngestionException(kind, null, offset, detail);
    }

    public Kind kind() {
        return kind;
    }

    public String code() {
        return code;
    }

    public int offset() {
        return offset;
    }
}
