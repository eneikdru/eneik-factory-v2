package com.eneik.ontology.registry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the ontology catalogue JSON into validated {@link OntologyEntity} records.
 *
 * <p>Deliberately dependency-free: the project has no JSON library on its
 * classpath, and the catalogue has a fixed, flat shape. The parser therefore
 * scans for object boundaries and extracts only the coded fields it needs,
 * ignoring any human-readable name field entirely.
 *
 * <p>Validation rules (each maps to a machine-readable error kind):
 * <ul>
 *   <li>missing {@code code} -&gt; MISSING_CODE (reported by offset)</li>
 *   <li>duplicate {@code code} -&gt; DUPLICATE_CODE (reported by code)</li>
 *   <li>free text in a coded field -&gt; FREE_TEXT_IN_CODED_FIELD (reported by offset)</li>
 *   <li>missing {@code slot} -&gt; MISSING_SLOT (reported by offset)</li>
 * </ul>
 */
public final class OntologyCatalogueParser {

    private static final Pattern CODE_FIELD = Pattern.compile("\\\"code\\\"\\s*:\\s*\\\"([^\"]*)\\\"");
    private static final Pattern SLOT_FIELD = Pattern.compile("\\\"slot\\\"\\s*:\\s*\\\"([^\"]*)\\\"");
    private static final Pattern BASE_WEIGHT_FIELD = Pattern.compile("\\\"base_weight\\\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern MAX_WEIGHT_FIELD = Pattern.compile("\\\"max_weight\\\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern ENT_CODE = Pattern.compile("ENT-[0-9]{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-[0-9]{2}");

    private static final double DEFAULT_BASE_WEIGHT = 1.0d;
    private static final double DEFAULT_MAX_WEIGHT = 1.5d;

    public List<OntologyEntity> parse(String json) {
        if (json == null) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.MALFORMED_ENTRY, 0, "null document");
        }
        List<int[]> spans = objectSpans(json);
        List<OntologyEntity> entities = new ArrayList<>(spans.size());
        Set<String> seenCodes = new HashSet<>();
        for (int[] span : spans) {
            String body = json.substring(span[0], span[1]);
            int offset = span[0];
            OntologyEntity entity = parseEntry(body, offset);
            if (!seenCodes.add(entity.code())) {
                throw OntologyIngestionException.ofCode(
                        OntologyIngestionException.Kind.DUPLICATE_CODE, entity.code());
            }
            entities.add(entity);
        }
        return entities;
    }

    private OntologyEntity parseEntry(String body, int offset) {
        Matcher codeMatcher = CODE_FIELD.matcher(body);
        if (!codeMatcher.find()) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.MISSING_CODE, offset);
        }
        String rawCode = codeMatcher.group(1);
        if (!ENT_CODE.matcher(rawCode).matches()) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.FREE_TEXT_IN_CODED_FIELD, offset);
        }

        Matcher slotMatcher = SLOT_FIELD.matcher(body);
        if (!slotMatcher.find()) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.MISSING_SLOT, offset);
        }
        String rawSlot = slotMatcher.group(1);
        if (!SLOT_CODE.matcher(rawSlot).matches()) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.FREE_TEXT_IN_CODED_FIELD, offset);
        }

        double baseWeight = DEFAULT_BASE_WEIGHT;
        Matcher baseMatcher = BASE_WEIGHT_FIELD.matcher(body);
        if (baseMatcher.find()) {
            baseWeight = Double.parseDouble(baseMatcher.group(1));
        }
        double maxWeight = DEFAULT_MAX_WEIGHT;
        Matcher maxMatcher = MAX_WEIGHT_FIELD.matcher(body);
        if (maxMatcher.find()) {
            maxWeight = Double.parseDouble(maxMatcher.group(1));
        }
        if (maxWeight < baseWeight) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.INVALID_WEIGHT, offset);
        }
        return new OntologyEntity(rawCode, rawSlot, baseWeight, maxWeight);
    }

    /**
     * Returns [start, end) spans of top-level JSON objects inside the document.
     * Tracks string state so braces inside string literals are ignored.
     */
    private List<int[]> objectSpans(String json) {
        List<int[]> spans = new ArrayList<>();
        int depth = 0;
        int start = -1;
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                if (depth == 0) {
                    start = i;
                }
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    spans.add(new int[] {start, i + 1});
                    start = -1;
                }
                if (depth < 0) {
                    throw OntologyIngestionException.ofOffset(
                            OntologyIngestionException.Kind.MALFORMED_ENTRY, i, "unbalanced braces");
                }
            }
        }
        if (depth != 0 || inString) {
            throw OntologyIngestionException.ofOffset(
                    OntologyIngestionException.Kind.MALFORMED_ENTRY, json.length(), "unterminated document");
        }
        return spans;
    }
}
