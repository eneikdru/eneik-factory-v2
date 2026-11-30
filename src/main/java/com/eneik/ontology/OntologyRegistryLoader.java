package com.eneik.ontology;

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
 * Parses the ontology catalogue into a validated {@link OntologyRegistry}.
 *
 * <p>Validation rules:
 * <ul>
 *   <li>every entry must carry a code matching {@code ENT-\d{3}};</li>
 *   <li>codes must be unique across the catalogue;</li>
 *   <li>every entry must be bound to a slot matching {@code SLOT-\d{2}};</li>
 *   <li>coded fields must not carry free text.</li>
 * </ul>
 * Failures raise {@link OntologyIngestionException} naming only the code or the
 * file offset, never a real entity name.
 */
public final class OntologyRegistryLoader {

    private static final Pattern CODE_PATTERN = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_PATTERN = Pattern.compile("SLOT-\\d{2}");

    private final ObjectMapper mapper;

    public OntologyRegistryLoader() {
        this(new ObjectMapper());
    }

    public OntologyRegistryLoader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public OntologyRegistry load(InputStream source) {
        JsonNode root;
        try {
            root = mapper.readTree(source);
        } catch (IOException failure) {
            throw new OntologyIngestionException(
                    OntologyIngestionException.Reason.MALFORMED_ENTRY, "offset=0");
        }
        JsonNode entries = root.isArray() ? root : root.path("entities");
        if (!entries.isArray()) {
            throw new OntologyIngestionException(
                    OntologyIngestionException.Reason.MALFORMED_ENTRY, "offset=0");
        }

        List<OntologyEntity> parsed = new ArrayList<>();
        Set<String> seenCodes = new HashSet<>();
        int offset = 0;
        for (JsonNode entry : entries) {
            offset++;
            String code = textOrNull(entry, "code");
            String slot = textOrNull(entry, "slot");

            if (code == null || code.isEmpty()) {
                throw new OntologyIngestionException(
                        OntologyIngestionException.Reason.MISSING_CODE, "offset=" + offset);
            }
            if (!CODE_PATTERN.matcher(code).matches()) {
                throw new OntologyIngestionException(
                        OntologyIngestionException.Reason.FREE_TEXT_IN_CODED_FIELD, "code=" + code);
            }
            if (!seenCodes.add(code)) {
                throw new OntologyIngestionException(
                        OntologyIngestionException.Reason.DUPLICATE_CODE, "code=" + code);
            }
            if (slot == null || !SLOT_PATTERN.matcher(slot).matches()) {
                throw new OntologyIngestionException(
                        OntologyIngestionException.Reason.INVALID_SLOT, "code=" + code);
            }
            parsed.add(new OntologyEntity(code, slot));
        }
        return new OntologyRegistry(parsed);
    }

    private static String textOrNull(JsonNode entry, String field) {
        JsonNode value = entry.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            return null;
        }
        return value.asText();
    }
}
