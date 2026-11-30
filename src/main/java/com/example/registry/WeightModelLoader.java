package com.example.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parses the ontology catalogue into a validated, code-only registry model.
 *
 * <p>Validation is strict and name-blind: a missing code, a repeated code, or
 * free text in a coded field fails with a {@link RegistryException} that names
 * only the code token or the file offset, never the real entity name.
 */
public final class WeightModelLoader {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-\\d{2}$");
    private static final int MIN_SLOT = 0;
    private static final int MAX_SLOT = 12;

    private final ObjectMapper mapper;

    public WeightModelLoader() {
        this(new ObjectMapper());
    }

    public WeightModelLoader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * Loads and validates the catalogue from the supplied stream.
     */
    public List<EntityRecord> load(InputStream in) {
        JsonNode root;
        try {
            root = mapper.readTree(in);
        } catch (IOException e) {
            throw new RegistryException(
                    RegistryError.UNREADABLE_CATALOGUE, null, "catalogue is not valid JSON");
        }
        if (root == null || !root.isArray()) {
            throw new RegistryException(
                    RegistryError.UNREADABLE_CATALOGUE, null, "catalogue root must be an array");
        }

        List<EntityRecord> records = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();
        int offset = 0;
        for (JsonNode entry : root) {
            offset++;
            records.add(parseEntry(entry, offset, seenCodes));
        }
        return records;
    }

    private EntityRecord parseEntry(JsonNode entry, int offset, Set<String> seenCodes) {
        if (entry == null || !entry.isObject()) {
            throw new RegistryException(
                    RegistryError.FREE_TEXT_IN_CODED_FIELD, null, offset, "entry must be an object");
        }

        JsonNode codeNode = entry.get("code");
        if (codeNode == null || codeNode.isNull() || codeNode.asText().isEmpty()) {
            throw new RegistryException(RegistryError.MISSING_CODE, null, offset, "entry has no code");
        }
        String code = codeNode.asText();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryException(
                    RegistryError.MALFORMED_CODE, null, offset, "code must match ENT-xxx");
        }
        if (!seenCodes.add(code)) {
            throw new RegistryException(RegistryError.DUPLICATE_CODE, code, offset, "repeated code");
        }

        JsonNode slotNode = entry.get("slot");
        if (slotNode == null || slotNode.isNull() || slotNode.asText().isEmpty()) {
            throw new RegistryException(
                    RegistryError.FREE_TEXT_IN_CODED_FIELD, code, offset, "entry has no slot");
        }
        String slot = slotNode.asText();
        if (!SLOT_PATTERN.matcher(slot).matches()) {
            throw new RegistryException(
                    RegistryError.MALFORMED_SLOT, code, offset, "slot must match SLOT-xx");
        }
        int slotIndex = Integer.parseInt(slot.substring("SLOT-".length()));
        if (slotIndex < MIN_SLOT || slotIndex > MAX_SLOT) {
            throw new RegistryException(
                    RegistryError.MALFORMED_SLOT, code, offset, "slot outside SLOT-00..SLOT-12");
        }

        double baseWeight = readWeight(entry, "base_weight", code, offset);
        double maxWeight = readWeight(entry, "max_weight", code, offset);
        if (maxWeight < baseWeight) {
            throw new RegistryException(
                    RegistryError.INVALID_WEIGHT, code, offset, "max_weight below base_weight");
        }

        return new EntityRecord(code, slot, baseWeight, maxWeight);
    }

    private double readWeight(JsonNode entry, String field, String code, int offset) {
        JsonNode node = entry.get(field);
        if (node == null || node.isNull() || !node.isNumber()) {
            throw new RegistryException(
                    RegistryError.INVALID_WEIGHT, code, offset, field + " must be numeric");
        }
        return node.asDouble();
    }
}
