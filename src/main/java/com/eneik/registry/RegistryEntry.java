package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * One coded registry entry: a rigid code, its owning slot, and coded metadata.
 *
 * <p>There is deliberately no real-name field. The type system enforces the leak guarantee
 * at the backend layer: a value that cannot be constructed cannot be serialized.
 */
public final class RegistryEntry {

    private final String code;
    private final String slot;
    private final Map<String, String> metadata;

    public RegistryEntry(String code, String slot, Map<String, String> metadata) {
        this.code = Objects.requireNonNull(code, "code");
        this.slot = Objects.requireNonNull(slot, "slot");
        this.metadata = metadata == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public String code() {
        return code;
    }

    public String slot() {
        return slot;
    }

    public Map<String, String> metadata() {
        return metadata;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RegistryEntry)) {
            return false;
        }
        RegistryEntry other = (RegistryEntry) o;
        return code.equals(other.code) && slot.equals(other.slot) && metadata.equals(other.metadata);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, slot, metadata);
    }

    @Override
    public String toString() {
        return "RegistryEntry{code=" + code + ", slot=" + slot + "}";
    }
}
