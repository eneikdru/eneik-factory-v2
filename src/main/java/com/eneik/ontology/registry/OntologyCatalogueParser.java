package com.eneik.ontology.registry;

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
 * Parses {@code ONTOLOGY_ENTITIES.json} into a validated {@link OntologyRegistry}.
 *
 * <p>Validation is strict and code-only: every entry must carry a well-formed
 * {@code ENT-xxx} code, a well-formed {@code SLOT-xx} binding and numeric
 * weights. Free text in a coded field is rejected. Errors name the code or the
 * file offset, never the real name.
 */
public final class OntologyCatalogueParser {

    private static final Pattern CODE_PATTERN = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_PATTERN = Pattern.compile("SLOT-\\d{2}");

    private final ObjectMapper mapper;

    public OntologyCatalogueParser() {
        this(new ObjectMapper());
    }

    public OntologyCatalogueParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public OntologyRegistry parse(InputStream input) {
        JsonNode root;
        try {
            root = mapper.readTree(input);
        } catch (IOException failure) {
            throw new OntologyIngestionException("MALFORMED_JSON", "offset=0", "catalogue is not valid JSON");
        }
        JsonNode entries = root.isArray() ? root : root.get("entities");
        if (entries == null || !entries.isArray()) {
            throw new OntologyIngestionException("MISSING_ENTITIES", "offset=0", "catalogue has no entities array");
        }

        List<OntologyEntity> parsed = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();
        for (int index = 0; index < entries.size(); index++) {
            JsonNode entry = entries.get(index);
            String subject = "offset=" + index;

            JsonNode codeNode = entry.get("code");
            if (codeNode == null || !codeNode.isTextual()) {
                throw new OntologyIngestionException("MISSING_CODE", subject, "entry has no textual code");
            }
            String code = codeNode.asText();
            if (!CODE_PATTERN.matcher(code).matches()) {
                throw new OntologyIngestionException("INVALID_CODE", subject, "code is not of the form ENT-xxx");
            }
            if (!seenCodes.add(code)) {
                throw new OntologyIngestionException("DUPLICATE_CODE", code, "code appears more than once");
            }

            JsonNode slotNode = entry.get("slot");
            if (slotNode == null || !slotNode.isTextual()) {
                throw new OntologyIngestionException("MISSING_SLOT", code, "entry has no textual slot binding");
            }
            String slot = slotNode.asText();
            if (!SLOT_PATTERN.matcher(slot).matches()) {
                throw new OntologyIngestionException("INVALID_SLOT", code, "slot is not of the form SLOT-xx");
            }

            double baseWeight = requireNumber(entry, "base_weight", code);
            double maxWeight = requireNumber(entry, "max_weight", code);
            if (maxWeight < baseWeight) {
                throw new OntologyIngestionException("INVALID_WEIGHT", code, "max_weight is below base_weight");
            }

            parsed.add(new OntologyEntity(code, slot, baseWeight, maxWeight));
        }

        return new OntologyRegistry(parsed);
    }

    private static double requireNumber(JsonNode entry, String field, String code) {
        JsonNode node = entry.get(field);
        if (node == null || !node.isNumber()) {
            throw new OntologyIngestionException("MISSING_WEIGHT", code, field + " is not numeric");
        }
        return node.asDouble();
    }
}
