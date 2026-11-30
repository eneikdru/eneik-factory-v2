package com.eneik.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Read-only lookup over the coded entity registry.
 *
 * <p>The registry is keyed by code (a rigid designator). The real name of an entity is never
 * exposed by this service: every response carries only the code, the owning slot and coded
 * metadata. Slot lookups return member codes in stable (lexicographic) order.
 */
@Service
public class CodedEntityLookupService {

    /** Coded error identifier for a malformed code. */
    public static final String ERROR_MALFORMED_CODE = "REGISTRY_MALFORMED_CODE";

    /** Coded error identifier for an unknown code. */
    public static final String ERROR_UNKNOWN_CODE = "REGISTRY_UNKNOWN_CODE";

    /** Coded error identifier for an unknown slot. */
    public static final String ERROR_UNKNOWN_SLOT = "REGISTRY_UNKNOWN_SLOT";

    private static final String DEFAULT_RESOURCE = "/ontology/entity-registry.json";

    private final Map<String, CodedEntity> byCode;
    private final Map<String, List<String>> codesBySlot;

    public CodedEntityLookupService() {
        this(DEFAULT_RESOURCE);
    }

    public CodedEntityLookupService(String classpathResource) {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = CodedEntityLookupService.class.getResourceAsStream(classpathResource)) {
            if (in == null) {
                throw new IllegalStateException("Registry resource not found: " + classpathResource);
            }
            JsonNode root = mapper.readTree(in);
            Map<String, CodedEntity> codes = new LinkedHashMap<>();
            Map<String, List<String>> slots = new TreeMap<>();
            for (JsonNode node : root.path("entities")) {
                String code = node.path("code").asText(null);
                String slot = node.path("slot").asText(null);
                if (code == null || slot == null) {
                    continue;
                }
                Map<String, String> metadata = new LinkedHashMap<>();
                JsonNode meta = node.path("metadata");
                if (meta.isObject()) {
                    meta.fieldNames().forEachRemaining(f -> metadata.put(f, meta.path(f).asText()));
                }
                codes.put(code, new CodedEntity(code, slot, Collections.unmodifiableMap(metadata)));
                slots.computeIfAbsent(slot, k -> new ArrayList<>()).add(code);
            }
            slots.values().forEach(list -> list.sort(String::compareTo));
            this.byCode = Collections.unmodifiableMap(codes);
            Map<String, List<String>> frozen = new TreeMap<>();
            slots.forEach((k, v) -> frozen.put(k, Collections.unmodifiableList(v)));
            this.codesBySlot = Collections.unmodifiableMap(frozen);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load coded entity registry", e);
        }
    }

    /**
     * Resolves a code to its owning slot and coded metadata.
     *
     * @throws RegistryException with a coded identifier when the code is malformed or unknown
     */
    public CodedEntity resolveCode(String code) {
        if (code == null || code.isBlank() || !code.matches("[A-Z]{3}-[0-9]{3}")) {
            throw new RegistryException(ERROR_MALFORMED_CODE, 400);
        }
        CodedEntity entity = byCode.get(code);
        if (entity == null) {
            throw new RegistryException(ERROR_UNKNOWN_CODE, 404);
        }
        return entity;
    }

    /**
     * Resolves a slot to all member codes in stable order.
     *
     * @throws RegistryException with a coded identifier when the slot is unknown
     */
    public List<String> resolveSlot(String slot) {
        if (slot == null || slot.isBlank()) {
            throw new RegistryException(ERROR_UNKNOWN_SLOT, 404);
        }
        List<String> codes = codesBySlot.get(slot);
        if (codes == null) {
            throw new RegistryException(ERROR_UNKNOWN_SLOT, 404);
        }
        return codes;
    }

    /** Returns the coded entity for a code, if present, without throwing. */
    public Optional<CodedEntity> findCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }
}
