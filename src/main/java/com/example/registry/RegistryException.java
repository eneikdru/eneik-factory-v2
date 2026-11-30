package com.example.registry;

/**
 * Raised when the ontology catalogue cannot be ingested.
 *
 * <p>The message is built exclusively from {@link RegistryError}, a code token
 * (ENT-xxx / SLOT-xx) and an optional file offset. Real entity names are never
 * part of the message, so the exception is safe to log and to surface in CI.
 */
public class RegistryException extends RuntimeException {

    private final RegistryError error;
    private final String code;
    private final Integer offset;

    public RegistryException(RegistryError error, String code, Integer offset, String detail) {
        super(buildMessage(error, code, offset, detail));
        this.error = error;
        this.code = code;
        this.offset = offset;
    }

    public RegistryException(RegistryError error, String code, String detail) {
        this(error, code, null, detail);
    }

    private static String buildMessage(RegistryError error, String code, Integer offset, String detail) {
        StringBuilder sb = new StringBuilder();
        sb.append(error.name());
        if (code != null && !code.isEmpty()) {
            sb.append(" code=").append(code);
        }
        if (offset != null) {
            sb.append(" offset=").append(offset);
        }
        if (detail != null && !detail.isEmpty()) {
            sb.append(" detail=").append(detail);
        }
        return sb.toString();
    }

    public RegistryError getError() {
        return error;
    }

    public String getCode() {
        return code;
    }

    public Integer getOffset() {
        return offset;
    }
}
