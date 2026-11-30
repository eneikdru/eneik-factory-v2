package com.eneik.registry.ontology;

/**
 * Machine-readable ingestion failure. The message deliberately carries only a
 * coded identifier (ENT-xxx / SLOT-xx) or a file offset - never a real name.
 */
public class OntologyRegistryException extends RuntimeException {

    public enum Reason {
        MISSING_CODE,
        DUPLICATE_CODE,
        INVALID_CODE,
        MISSING_SLOT,
        INVALID_SLOT,
        FREE_TEXT_IN_CODED_FIELD,
        MALFORMED_CATALOGUE
    }

    private final Reason reason;
    private final String code;
    private final int offset;

    public OntologyRegistryException(Reason reason, String code, int offset, String detail) {
        super(buildMessage(reason, code, offset, detail));
        this.reason = reason;
        this.code = code;
        this.offset = offset;
    }

    private static String buildMessage(Reason reason, String code, int offset, String detail) {
        StringBuilder sb = new StringBuilder();
        sb.append(reason.name());
        if (code != null) {
            sb.append(" code=").append(code);
        }
        if (offset >= 0) {
            sb.append(" offset=").append(offset);
        }
        if (detail != null && !detail.isEmpty()) {
            sb.append(" detail=").append(detail);
        }
        return sb.toString();
    }

    public Reason getReason() {
        return reason;
    }

    public String getCode() {
        return code;
    }

    public int getOffset() {
        return offset;
    }
}
