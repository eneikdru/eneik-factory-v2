package com.example.registry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Validated, code-only registry of ontology entities.
 *
 * <p>Ingestion is a pure function of the catalogue bytes: running it twice on
 * the same file yields an identical registry and never duplicates records.
 * Slot lookups return members in stable deterministic (code) order.
 */
public class EntityRegistryService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-\\d{2}$");

    private final Map<String, EntityRecord> byCode = new LinkedHashMap<>();
    private final Map<String, List<EntityRecord>> bySlot = new TreeMap<>();

    /**
     * Ingests a catalogue document and replaces the registry state atomically.
     *
     * <p>Validation happens against a staging map first; the live registry is
     * only swapped once the whole document is proven consistent, so a failed
     * ingestion leaves the previous state untouched.
     */
    public synchronized void ingest(String catalogueJson) {
        if (catalogueJson == null) {
            throw new RegistryException(RegistryError.MALFORMED_CATALOGUE, null, 0, "null_document");
        }
        Map<String, EntityRecord> staged = new LinkedHashMap<>();
        List<Map<String, Object>> entries = CatalogueParser.parseEntries(catalogueJson);
        for (int i = 0; i < entries.size(); i++) {
            Map<String, Object> entry = entries.get(i);
            int offset = CatalogueParser.offsetOf(entry, i);
            EntityRecord record = validate(entry, offset);
            if (staged.containsKey(record.code())) {
                throw new RegistryException(
                        RegistryError.DUPLICATE_CODE, record.code(), offset, "duplicate");
            }
            staged.put(record.code(), record);
        }
        Map<String, List<EntityRecord>> stagedBySlot = new TreeMap<>();
        for (EntityRecord record : staged.values()) {
            stagedBySlot.computeIfAbsent(record.slot(), key -> new ArrayList<>()).add(record);
        }
        for (List<EntityRecord> members : stagedBySlot.values()) {
            members.sort((a, b) -> a.code().compareTo(b.code()));
        }
        byCode.clear();
        byCode.putAll(staged);
        bySlot.clear();
        bySlot.putAll(stagedBySlot);
    }

    /** Ingests a catalogue from a classpath or file-backed stream. */
    public synchronized void ingest(InputStream catalogueStream) {
        try {
            ingest(new String(catalogueStream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new RegistryException(RegistryError.MALFORMED_CATALOGUE, null, 0, "unreadable_stream");
        }
    }

    private EntityRecord validate(Map<String, Object> entry, int offset) {
        Object rawCode = entry.get("code");
        if (rawCode == null || String.valueOf(rawCode).trim().isEmpty()) {
            throw new RegistryException(RegistryError.MISSING_CODE, null, offset, "absent");
        }
        String code = String.valueOf(rawCode).trim();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryException(RegistryError.INVALID_CODE_FORMAT, null, offset, "expected_ENT_NNN");
        }
        Object rawSlot = entry.get("slot");
        if (rawSlot == null || String.valueOf(rawSlot).trim().isEmpty()) {
            throw new RegistryException(RegistryError.MISSING_SLOT, code, offset, "absent");
        }
        String slot = String.valueOf(rawSlot).trim();
        if (!SLOT_PATTERN.matcher(slot).matches()) {
            throw new RegistryException(RegistryError.INVALID_SLOT_FORMAT, code, offset, "expected_SLOT_NN");
        }
        double baseWeight = readWeight(entry, "base_weight", code, offset);
        double maxWeight = readWeight(entry, "max_weight", code, offset);
        if (maxWeight < baseWeight) {
            throw new RegistryException(RegistryError.INVALID_WEIGHT, code, offset, "max_below_base");
        }
        return new EntityRecord(code, slot, baseWeight, maxWeight);
    }

    private double readWeight(Map<String, Object> entry, String field, String code, int offset) {
        Object raw = entry.get(field);
        if (raw == null) {
            throw new RegistryException(RegistryError.INVALID_WEIGHT, code, offset, "missing_" + field);
        }
        if (raw instanceof Number) {
            return ((Number) raw).doubleValue();
        }
        String text = String.valueOf(raw).trim();
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new RegistryException(RegistryError.FREE_TEXT_IN_CODED_FIELD, code, offset, field);
        }
    }

    public synchronized int size() {
        return byCode.size();
    }

    public synchronized EntityRecord byCode(String code) {
        return byCode.get(code);
    }

    /** Members of a slot, ordered by code. Empty list when the slot is unknown. */
    public synchronized List<EntityRecord> bySlot(String slot) {
        List<EntityRecord> members = bySlot.get(slot);
        if (members == null) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(members));
    }

    public synchronized List<String> codes() {
        return Collections.unmodifiableList(new ArrayList<>(byCode.keySet()));
    }
}
