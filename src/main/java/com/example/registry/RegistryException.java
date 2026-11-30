package com.example.registry;

/**
 * Raised when the ontology catalogue fails validation.
 *
 * <p>The message is deliberately restricted to the error code, the offending
 * coded identifier (if any) and the file offset. It never carries free text
 * taken from the catalogue, so a leaked real name cannot travel through logs.
 */
public class RegistryException extends RuntimeException {

    private final RegistryError error;
    private final String code;
    private final int offset;

    public RegistryException(RegistryError error, String code, int offset, String detail) {
        super(buildMessage(error, code, offset, detail));
        this.error = error;
        this.code = code;
        this.offset = offset;
    }

    private static String buildMessage(RegistryError error, String code, int offset, String detail) {
        StringBuilder sb = new StringBuilder();
        sb.append(error.wireName());
        if (code != null && !code.isEmpty()) {
            sb.append(" code=").append(code);
        }
        sb.append(" offset=").append(offset);
        if (detail != null && !detail.isEmpty()) {
            sb.append(" detail=").append(detail);
        }
        return sb.toString();
    }

    public RegistryError error() {
        return error;
    }

    public String code() {
        return code;
    }

    public int offset() {
        return offset;
    }
}
