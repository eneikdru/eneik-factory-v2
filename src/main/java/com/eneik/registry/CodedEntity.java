package com.eneik.registry;

import java.util.Map;
import java.util.Objects;

/**
 * A coded entity as exposed by the read-only registry lookup.
 *
 * <p>Deliberately carries no real-name field: the code is the only identity this type exposes.
 */
public final class CodedEntity {

    private final String code;
    private final String slot;
    private final Map<String, String> metadata;

    public CodedEntity(String code, String slot, Map<String, String> metadata) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    public String getCode() {
        return code;
    }

    public String getSlot() {
        return slot;
    }

    public Map<String, String> getMetadata() {
        return metadata;
    }
}
