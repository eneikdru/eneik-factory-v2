package com.eneik.registry.ontology;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Parses ONTOLOGY_ENTITIES.json into a validated {@link OntologyRegistry}.
 *
 * <p>Validation is total and deterministic. Any failure raises an
 * {@link OntologyRegistryException} whose message names only a code or a file
 * offset - never a real name.
 */
public final class OntologyRegistryLoader {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-\\d{2}$");

    private final ObjectMapper mapper;

    public OntologyRegistryLoader() {
        this(new ObjectMapper());
    }

    public OntologyRegistryLoader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public OntologyRegistry load(Path catalogue) throws IOException {
        try (InputStream in = Files.newInputStream(catalogue)) {
            return load(in);
        }
    }

    public OntologyRegistry load(InputStream in) throws IOException {
        JsonNode root = mapper.readTree(in);
        return fromJson(root);
    }

    public OntologyRegistry fromJson(JsonNode root) {
        if (root == null || !root.isArray()) {
            throw new OntologyRegistryException(
                    OntologyRegistryException.Reason.MALFORMED_CATALOGUE, null, -1, "expected top-level array");
        }

        Map<String, OntologyEntity> byCode = new LinkedHashMap<>();
        int offset = 0;
        for (JsonNode node : root) {
            offset++;
            if (node == null || !node.isObject()) {
                throw new OntologyRegistryException(
                        OntologyRegistryException.Reason.MALFORMED_CATALOGUE, null, offset, "expected object entry");
            }

            String code = readCodedField(node, "code", offset);
            String slot = readCodedField(node, "slot", offset);

            if (!CODE_PATTERN.matcher(code).matches()) {
                throw new OntologyRegistryException(
                        OntologyRegistryException.Reason.INVALID_CODE, code, offset, "expected ENT-NNN");
            }
            if (!SLOT_PATTERN.matcher(slot).matches()) {
                throw new OntologyRegistryException(
                        OntologyRegistryException.Reason.INVALID_SLOT, code, offset, "expected SLOT-NN");
            }
            if (byCode.containsKey(code)) {
                throw new OntologyRegistryException(
                        OntologyRegistryException.Reason.DUPLICATE_CODE, code, offset, null);
            }

            byCode.put(code, new OntologyEntity(code, slot));
        }

        return new OntologyRegistry(byCode);
    }

    private static String readCodedField(JsonNode node, String field, int offset) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            OntologyRegistryException.Reason reason = "code".equals(field)
                    ? OntologyRegistryException.Reason.MISSING_CODE
                    : OntologyRegistryException.Reason.MISSING_SLOT;
            throw new OntologyRegistryException(reason, null, offset, "missing " + field);
        }
        if (!value.isTextual()) {
            throw new OntologyRegistryException(
                    OntologyRegistryException.Reason.FREE_TEXT_IN_CODED_FIELD, null, offset,
                    field + " must be a coded string");
        }
        String text = value.asText();
        if (text.isEmpty() || text.contains(" ")) {
            throw new OntologyRegistryException(
                    OntologyRegistryException.Reason.FREE_TEXT_IN_CODED_FIELD, null, offset,
                    field + " must not contain free text");
        }
        return text;
    }
}
