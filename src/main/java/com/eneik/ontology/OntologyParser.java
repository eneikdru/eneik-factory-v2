package com.eneik.ontology;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal, dependency-free parser and validator for the anonymised ontology base.
 *
 * <p>The accepted format is the restricted YAML subset used by
 * {@code ontology-base.yaml}: a top-level {@code version}, a {@code slots} list of
 * {@code id}/{@code label} pairs, and an {@code entities} list of
 * {@code id}/{@code tier}/{@code baseWeight}/{@code maxWeight}/{@code slot} entries.
 * Parsing is deterministic and performs no I/O beyond the supplied stream.</p>
 */
public final class OntologyParser {

    public static final int EXPECTED_ENTITY_COUNT = 86;
    public static final int EXPECTED_SLOT_COUNT = 13;

    private static final Pattern ENTITY_ID = Pattern.compile("ENT-(\\d{3})");
    private static final Pattern SLOT_ID = Pattern.compile("SLOT-(\\d{2})");
    private static final Set<String> TIERS = Set.of("T1", "T2", "T3");

    private OntologyParser() {
    }

    public static OntologyDocument parse(InputStream in) throws IOException {
        String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return parse(text);
    }

    public static OntologyDocument parse(String text) {
        int version = 0;
        List<OntologySlot> slots = new ArrayList<>();
        List<OntologyRecord> entities = new ArrayList<>();

        String section = null;
        OntologySlotBuilder slot = null;
        OntologyRecordBuilder entity = null;

        for (String rawLine : text.split("\\R")) {
            String line = stripComment(rawLine);
            if (line.isBlank()) {
                continue;
            }
            String trimmed = line.trim();
            if (!line.startsWith(" ")) {
                if (trimmed.startsWith("version:")) {
                    version = Integer.parseInt(trimmed.substring("version:".length()).trim());
                    section = null;
                } else if (trimmed.equals("slots:")) {
                    section = "slots";
                } else if (trimmed.equals("entities:")) {
                    section = "entities";
                } else {
                    throw new OntologyValidationException("unexpected top-level key: " + trimmed);
                }
                continue;
            }
            if (trimmed.startsWith("- ")) {
                if ("slots".equals(section)) {
                    if (slot != null) {
                        slots.add(slot.build());
                    }
                    slot = new OntologySlotBuilder();
                    applySlotField(slot, trimmed.substring(2).trim());
                } else if ("entities".equals(section)) {
                    if (entity != null) {
                        entities.add(entity.build());
                    }
                    entity = new OntologyRecordBuilder();
                    applyEntityField(entity, trimmed.substring(2).trim());
                } else {
                    throw new OntologyValidationException("list item outside a known section: " + trimmed);
                }
            } else if ("slots".equals(section) && slot != null) {
                applySlotField(slot, trimmed);
            } else if ("entities".equals(section) && entity != null) {
                applyEntityField(entity, trimmed);
            } else {
                throw new OntologyValidationException("unexpected line: " + trimmed);
            }
        }
        if (slot != null) {
            slots.add(slot.build());
        }
        if (entity != null) {
            entities.add(entity.build());
        }

        OntologyDocument document = new OntologyDocument(version, List.copyOf(slots), List.copyOf(entities));
        validate(document);
        return document;
    }

    public static void validate(OntologyDocument document) {
        if (document.version() <= 0) {
            throw new OntologyValidationException("missing or invalid version");
        }
        validateSlots(document.slots());
        validateEntities(document.entities(), document.slots());
    }

    private static void validateSlots(List<OntologySlot> slots) {
        if (slots.size() != EXPECTED_SLOT_COUNT) {
            throw new OntologyValidationException(
                    "expected " + EXPECTED_SLOT_COUNT + " slots but found " + slots.size());
        }
        Set<String> seen = new LinkedHashSet<>();
        for (OntologySlot slot : slots) {
            if (slot.id() == null || !SLOT_ID.matcher(slot.id()).matches()) {
                throw new OntologyValidationException("invalid slot id: " + slot.id());
            }
            if (!seen.add(slot.id())) {
                throw new OntologyValidationException("duplicate slot id: " + slot.id());
            }
        }
        for (int i = 0; i < EXPECTED_SLOT_COUNT; i++) {
            String expected = String.format("SLOT-%02d", i);
            if (!seen.contains(expected)) {
                throw new OntologyValidationException("missing slot id: " + expected);
            }
        }
    }

    private static void validateEntities(List<OntologyRecord> entities, List<OntologySlot> slots) {
        if (entities.size() != EXPECTED_ENTITY_COUNT) {
            throw new OntologyValidationException(
                    "expected " + EXPECTED_ENTITY_COUNT + " entities but found " + entities.size());
        }
        Set<String> slotIds = new LinkedHashSet<>();
        for (OntologySlot slot : slots) {
            slotIds.add(slot.id());
        }
        Set<String> seen = new LinkedHashSet<>();
        for (OntologyRecord entity : entities) {
            if (entity.id() == null || !ENTITY_ID.matcher(entity.id()).matches()) {
                throw new OntologyValidationException("invalid entity id: " + entity.id());
            }
            if (!seen.add(entity.id())) {
                throw new OntologyValidationException("duplicate entity id: " + entity.id());
            }
            if (!TIERS.contains(entity.tier())) {
                throw new OntologyValidationException("invalid tier for " + entity.id() + ": " + entity.tier());
            }
            if (entity.baseWeight() <= 0.0 || entity.maxWeight() < entity.baseWeight()) {
                throw new OntologyValidationException("invalid weights for " + entity.id());
            }
            if (entity.slot() == null || !slotIds.contains(entity.slot())) {
                throw new OntologyValidationException("unknown slot reference for " + entity.id() + ": " + entity.slot());
            }
        }
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String expected = String.format("ENT-%03d", i);
            if (!seen.contains(expected)) {
                throw new OntologyValidationException("missing entity id: " + expected);
            }
        }
    }

    private static void applySlotField(OntologySlotBuilder builder, String field) {
        int idx = field.indexOf(':');
        if (idx < 0) {
            throw new OntologyValidationException("malformed slot field: " + field);
        }
        String key = field.substring(0, idx).trim();
        String value = field.substring(idx + 1).trim();
        switch (key) {
            case "id" -> builder.id = value;
            case "label" -> builder.label = value;
            default -> throw new OntologyValidationException("unknown slot field: " + key);
        }
    }

    private static void applyEntityField(OntologyRecordBuilder builder, String field) {
        int idx = field.indexOf(':');
        if (idx < 0) {
            throw new OntologyValidationException("malformed entity field: " + field);
        }
        String key = field.substring(0, idx).trim();
        String value = field.substring(idx + 1).trim();
        switch (key) {
            case "id" -> builder.id = value;
            case "tier" -> builder.tier = value;
            case "baseWeight" -> builder.baseWeight = Double.parseDouble(value);
            case "maxWeight" -> builder.maxWeight = Double.parseDouble(value);
            case "slot" -> builder.slot = value;
            default -> throw new OntologyValidationException("unknown entity field: " + key);
        }
    }

    private static String stripComment(String line) {
        int idx = line.indexOf('#');
        return idx < 0 ? line : line.substring(0, idx);
    }

    private static final class OntologySlotBuilder {
        private String id;
        private String label;

        OntologySlot build() {
            return new OntologySlot(id, label);
        }
    }

    private static final class OntologyRecordBuilder {
        private String id;
        private String tier;
        private double baseWeight;
        private double maxWeight;
        private String slot;

        OntologyRecord build() {
            return new OntologyRecord(id, tier, baseWeight, maxWeight, slot);
        }
    }
}
