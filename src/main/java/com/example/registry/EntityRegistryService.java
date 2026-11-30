package com.example.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Loads ONTOLOGY_ENTITIES.json into a validated, code-only registry.
 *
 * <p>Invariants enforced here:
 * <ul>
 *   <li>Every record carries a unique {@code ENT-xxx} code.</li>
 *   <li>Every record is bound to exactly one {@code SLOT-xx}.</li>
 *   <li>Coded fields never carry free text; only the code is retained.</li>
 *   <li>Ingestion is idempotent: re-running on the same file yields identical state.</li>
 *   <li>Lookups by slot return members in stable deterministic (code-sorted) order.</li>
 * </ul>
 */
public class EntityRegistryService {

    private static final Pattern ENTITY_CODE = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_CODE = Pattern.compile("^SLOT-\\d{2}$");

    private final ObjectMapper objectMapper;
    private final Map<String, EntityRecord> byCode = new TreeMap<>();
    private final Map<String, List<String>> bySlot = new TreeMap<>();

    public EntityRegistryService() {
        this(new ObjectMapper());
    }

    public EntityRegistryService(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    /**
     * Ingest the catalogue from a classpath resource.
     */
    public synchronized void ingestClasspath(String resourcePath) {
        try (InputStream in = Thread.currentThread()
                .getContextClassLoader()
                .getResourceAsStream(stripLeadingSlash(resourcePath))) {
            if (in == null) {
                throw new RegistryException(RegistryError.MISSING_FILE,
                        "catalogue resource not found: " + resourcePath);
            }
            ingest(in);
        } catch (IOException e) {
            throw new RegistryException(RegistryError.IO_FAILURE,
                    "failed to read catalogue: " + resourcePath, e);
        }
    }

    /**
     * Ingest the catalogue from a filesystem path.
     */
    public synchronized void ingestFile(Path path) {
        Objects.requireNonNull(path, "path");
        if (!Files.isRegularFile(path)) {
            throw new RegistryException(RegistryError.MISSING_FILE,
                    "catalogue file not found: " + path);
        }
        try (InputStream in = Files.newInputStream(path)) {
            ingest(in);
        } catch (IOException e) {
            throw new RegistryException(RegistryError.IO_FAILURE,
                    "failed to read catalogue: " + path, e);
        }
    }

    /**
     * Ingest from an arbitrary stream. The stream is fully consumed but not closed.
     * On any validation failure the registry is left unchanged (atomic swap).
     */
    public synchronized void ingest(InputStream in) {
        Objects.requireNonNull(in, "in");
        JsonNode root;
        try {
            root = objectMapper.readTree(in);
        } catch (IOException e) {
            throw new RegistryException(RegistryError.INVALID_JSON,
                    "catalogue is not valid JSON", e);
        }
        if (root == null || !root.isArray()) {
            throw new RegistryException(RegistryError.INVALID_JSON,
                    "catalogue root must be a JSON array");
        }

        Map<String, EntityRecord> nextByCode = new TreeMap<>();
        Map<String, List<String>> nextBySlot = new TreeMap<>();

        int offset = 0;
        for (JsonNode node : root) {
            offset++;
            String code = requireCode(node, offset);
            String slot = requireSlot(node, offset);

            if (nextByCode.containsKey(code)) {
                throw new RegistryException(RegistryError.DUPLICATE_CODE,
                        "duplicate entity code at offset " + offset + ": " + code);
            }

            EntityRecord record = new EntityRecord(code, slot);
            nextByCode.put(code, record);
            nextBySlot.computeIfAbsent(slot, k -> new ArrayList<>()).add(code);
        }

        for (List<String> codes : nextBySlot.values()) {
            Collections.sort(codes);
        }

        byCode.clear();
        byCode.putAll(nextByCode);
        bySlot.clear();
        bySlot.putAll(nextBySlot);
    }

    private String requireCode(JsonNode node, int offset) {
        JsonNode codeNode = node.get("code");
        if (codeNode == null || !codeNode.isTextual()) {
            throw new RegistryException(RegistryError.MISSING_CODE,
                    "missing or non-textual code at offset " + offset);
        }
        String code = codeNode.asText();
        if (!ENTITY_CODE.matcher(code).matches()) {
            throw new RegistryException(RegistryError.INVALID_CODE,
                    "invalid entity code at offset " + offset + ": " + code);
        }
        return code;
    }

    private String requireSlot(JsonNode node, int offset) {
        JsonNode slotNode = node.get("slot");
        if (slotNode == null || !slotNode.isTextual()) {
            throw new RegistryException(RegistryError.MISSING_SLOT,
                    "missing or non-textual slot at offset " + offset);
        }
        String slot = slotNode.asText();
        if (!SLOT_CODE.matcher(slot).matches()) {
            throw new RegistryException(RegistryError.INVALID_SLOT,
                    "invalid slot code at offset " + offset + ": " + slot);
        }
        return slot;
    }

    private static String stripLeadingSlash(String path) {
        return path.startsWith("/") ? path.substring(1) : path;
    }

    public synchronized int size() {
        return byCode.size();
    }

    public synchronized EntityRecord findByCode(String code) {
        return byCode.get(code);
    }

    public synchronized List<EntityRecord> findBySlot(String slot) {
        List<String> codes = bySlot.get(slot);
        if (codes == null) {
            return Collections.emptyList();
        }
        List<EntityRecord> out = new ArrayList<>(codes.size());
        for (String code : codes) {
            out.add(byCode.get(code));
        }
        return Collections.unmodifiableList(out);
    }

    public synchronized Map<String, List<String>> slotIndex() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : bySlot.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
        }
        return Collections.unmodifiableMap(copy);
    }
}
