package com.example.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Parses the ontology catalogue JSON into a validated, code-only list of {@link OntologyEntity}.
 *
 * <p>Validation rules (each failure is machine-readable and names only a code or a file offset):
 * <ul>
 *   <li>every entry must carry a code matching {@code ENT-\d{3}};</li>
 *   <li>codes must be unique across the catalogue;</li>
 *   <li>every entry must be bound to a slot matching {@code SLOT-\d{2}};</li>
 *   <li>coded fields must not carry free text (whitespace or characters outside the code alphabet).</li>
 * </ul>
 *
 * <p>The loader is a pure function of the input bytes: the same file always yields the same list
 * in the same order, which makes repeated ingestion idempotent.
 */
public final class OntologyCatalogueLoader {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-\\d{2}$");
    private static final Pattern TIER_PATTERN = Pattern.compile("^T[123]$");

    private final ObjectMapper objectMapper;

    public OntologyCatalogueLoader() {
        this(new ObjectMapper());
    }

    public OntologyCatalogueLoader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<OntologyEntity> load(InputStream in) {
        JsonNode root;
        try {
            root = objectMapper.readTree(in);
        } catch (IOException e) {
            throw OntologyCatalogueException.forOffset(
                    OntologyCatalogueException.Reason.MALFORMED_CATALOGUE, -1, "unreadable-json");
        }
        if (root == null || !root.isArray()) {
            throw OntologyCatalogueException.forOffset(
                    OntologyCatalogueException.Reason.MALFORMED_CATALOGUE, -1, "expected-array");
        }

        Map<String, OntologyEntity> byCode = new LinkedHashMap<>();
        List<OntologyEntity> ordered = new ArrayList<>(root.size());

        for (int i = 0; i < root.size(); i++) {
            JsonNode entry = root.get(i);
            if (entry == null || !entry.isObject()) {
                throw OntologyCatalogueException.forOffset(
                        OntologyCatalogueException.Reason.MALFORMED_ENTRY, i, "expected-object");
            }

            String code = readCodedField(entry, "code", i, CODE_PATTERN,
                    OntologyCatalogueException.Reason.MISSING_CODE,
                    OntologyCatalogueException.Reason.INVALID_CODE);

            if (byCode.containsKey(code)) {
                throw OntologyCatalogueException.forCode(
                        OntologyCatalogueException.Reason.DUPLICATE_CODE, code, "duplicate");
            }

            String slot = readCodedField(entry, "slot", i, SLOT_PATTERN,
                    OntologyCatalogueException.Reason.INVALID_SLOT,
                    OntologyCatalogueException.Reason.INVALID_SLOT);

            String tier = readCodedField(entry, "tier", i, TIER_PATTERN,
                    OntologyCatalogueException.Reason.FREE_TEXT_IN_CODED_FIELD,
                    OntologyCatalogueException.Reason.FREE_TEXT_IN_CODED_FIELD);

            OntologyEntity entity = new OntologyEntity(code, slot, tier);
            byCode.put(code, entity);
            ordered.add(entity);
        }

        return ordered;
    }

    private static String readCodedField(JsonNode entry, String field, int index, Pattern pattern,
                                         OntologyCatalogueException.Reason missingReason,
                                         OntologyCatalogueException.Reason invalidReason) {
        JsonNode node = entry.get(field);
        if (node == null || node.isNull()) {
            throw OntologyCatalogueException.forOffset(missingReason, index, "missing-" + field);
        }
        if (!node.isTextual()) {
            throw OntologyCatalogueException.forOffset(invalidReason, index, "non-textual-" + field);
        }
        String value = node.asText();
        if (value.isEmpty()) {
            throw OntologyCatalogueException.forOffset(missingReason, index, "empty-" + field);
        }
        if (!pattern.matcher(value).matches()) {
            // Never echo the offending value: it may be a real name.
            throw OntologyCatalogueException.forOffset(invalidReason, index, "invalid-" + field);
        }
        return value;
    }
}
