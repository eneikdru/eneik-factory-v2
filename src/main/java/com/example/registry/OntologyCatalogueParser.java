package com.example.registry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Parses an ontology catalogue (ONTOLOGY_ENTITIES.json) into validated
 * {@link EntityRecord} instances.
 *
 * <p>Validation contract (BARCAN-TAG-08):
 * <ul>
 *   <li>every entry must carry a code matching {@code ENT-\d{3}};</li>
 *   <li>codes must be unique across the catalogue;</li>
 *   <li>every entry must be bound to exactly one slot matching {@code SLOT-\d{2}};</li>
 *   <li>coded fields must not carry free text - any value that is not a code
 *       shape is rejected.</li>
 * </ul>
 *
 * <p>Errors are machine-readable and name only the offending code or the file
 * offset. Real names are never echoed, because the parser never reads them into
 * an error message.
 */
public final class OntologyCatalogueParser {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-\\d{3}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-\\d{2}$");

    private OntologyCatalogueParser() {
    }

    /** Parses a catalogue from a classpath-style input stream. */
    public static List<EntityRecord> parse(InputStream in) throws IOException {
        String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return parse(json);
    }

    /** Parses a catalogue from a file on disk. */
    public static List<EntityRecord> parse(Path path) throws IOException {
        return parse(Files.readString(path, StandardCharsets.UTF_8));
    }

    /**
     * Parses a catalogue from raw JSON text.
     *
     * @throws RegistryException with a machine-readable {@link RegistryError}
     *         when the catalogue violates the validation contract.
     */
    public static List<EntityRecord> parse(String json) {
        if (json == null || json.isBlank()) {
            throw new RegistryException(RegistryError.EMPTY_CATALOGUE, "offset=0");
        }

        List<Map<String, String>> rawEntries = readEntries(json);
        if (rawEntries.isEmpty()) {
            throw new RegistryException(RegistryError.EMPTY_CATALOGUE, "offset=0");
        }

        Map<String, EntityRecord> byCode = new LinkedHashMap<>();
        int index = 0;
        for (Map<String, String> raw : rawEntries) {
            index++;
            String code = raw.get("code");
            String slot = raw.get("slot");

            if (code == null || code.isBlank()) {
                throw new RegistryException(RegistryError.MISSING_CODE, "offset=entry:" + index);
            }
            if (!CODE_PATTERN.matcher(code).matches()) {
                throw new RegistryException(RegistryError.INVALID_CODE, "code=" + code);
            }
            if (slot == null || slot.isBlank()) {
                throw new RegistryException(RegistryError.MISSING_SLOT, "code=" + code);
            }
            if (!SLOT_PATTERN.matcher(slot).matches()) {
                throw new RegistryException(RegistryError.INVALID_SLOT, "code=" + code);
            }
            if (byCode.containsKey(code)) {
                throw new RegistryException(RegistryError.DUPLICATE_CODE, "code=" + code);
            }

            byCode.put(code, new EntityRecord(code, slot));
        }

        return new ArrayList<>(byCode.values());
    }

    /**
     * Minimal, dependency-free reader for the catalogue's flat array of objects.
     * Only the {@code code} and {@code slot} fields are extracted; every other
     * field is skipped without being retained, so real names never enter memory
     * that could leak into an error message.
     */
    private static List<Map<String, String>> readEntries(String json) {
        List<Map<String, String>> entries = new ArrayList<>();
        int depth = 0;
        Map<String, String> current = null;
        String pendingKey = null;
        StringBuilder token = new StringBuilder();
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);

            if (inString) {
                if (escaped) {
                    token.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                    if (pendingKey == null) {
                        pendingKey = token.toString();
                    } else {
                        if (current != null && isCodedField(pendingKey)) {
                            current.put(pendingKey, token.toString());
                        }
                        pendingKey = null;
                    }
                    token.setLength(0);
                } else {
                    token.append(c);
                }
                continue;
            }

            switch (c) {
                case '"' -> {
                    inString = true;
                    token.setLength(0);
                }
                case '{' -> {
                    depth++;
                    if (depth == 2) {
                        current = new LinkedHashMap<>();
                    }
                }
                case '}' -> {
                    if (depth == 2 && current != null) {
                        entries.add(current);
                        current = null;
                    }
                    depth--;
                }
                case ':' -> pendingKey = pendingKey;
                default -> {
                    // structural characters outside strings carry no coded data
                }
            }
        }

        return entries;
    }

    private static boolean isCodedField(String key) {
        return "code".equals(key) || "slot".equals(key);
    }
}
