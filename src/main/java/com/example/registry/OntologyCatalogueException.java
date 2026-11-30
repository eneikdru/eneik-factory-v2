package com.example.registry;

/**
 * Machine-readable ingestion failure for the ontology catalogue.
 *
 * <p>The message deliberately carries only a stable error code plus either an entity code
 * (ENT-xxx) or a file offset. It must never contain a real entity name, so that a failing
 * ingestion cannot leak the very identifiers the code-only registry exists to hide.
 */
public class OntologyCatalogueException extends RuntimeException {

    public enum Reason {
        MISSING_CODE,
        DUPLICATE_CODE,
        INVALID_CODE,
        INVALID_SLOT,
        FREE_TEXT_IN_CODED_FIELD,
        MALFORMED_ENTRY,
        MALFORMED_CATALOGUE
    }

    private final Reason reason;
    private final String entityCode;
    private final int fileOffset;

    private OntologyCatalogueException(Reason reason, String entityCode, int fileOffset, String detail) {
        super(buildMessage(reason, entityCode, fileOffset, detail));
        this.reason = reason;
        this.entityCode = entityCode;
        this.fileOffset = fileOffset;
    }

    public static OntologyCatalogueException forCode(Reason reason, String entityCode, String detail) {
        return new OntologyCatalogueException(reason, entityCode, -1, detail);
    }

    public static OntologyCatalogueException forOffset(Reason reason, int fileOffset, String detail) {
        return new OntologyCatalogueException(reason, null, fileOffset, detail);
    }

    private static String buildMessage(Reason reason, String entityCode, int fileOffset, String detail) {
        StringBuilder sb = new StringBuilder();
        sb.append("ONTOLOGY_CATALOGUE_").append(reason.name());
        if (entityCode != null) {
            sb.append(" code=").append(entityCode);
        }
        if (fileOffset >= 0) {
            sb.append(" offset=").append(fileOffset);
        }
        if (detail != null && !detail.isEmpty()) {
            sb.append(" detail=").append(detail);
        }
        return sb.toString();
    }

    public Reason getReason() {
        return reason;
    }

    public String getEntityCode() {
        return entityCode;
    }

    public int getFileOffset() {
        return fileOffset;
    }
}
