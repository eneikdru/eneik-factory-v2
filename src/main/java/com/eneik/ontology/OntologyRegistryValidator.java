package com.eneik.ontology;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates the anonymised ontology registry content.
 *
 * <p>Invariants enforced (BARCAN-TAG-08, SUBSTITUTIVITY-SALVA-VERITATE):
 * <ul>
 *   <li>exactly 86 entities with ids ENT-001..ENT-086, no duplicates, no gaps;</li>
 *   <li>exactly 13 slots with ids SLOT-00..SLOT-12, no duplicates, no gaps;</li>
 *   <li>every entity carries tier, baseWeight, maxWeight and a slot reference;</li>
 *   <li>tier weights match the declared tier table (T1 1.0/1.5, T2 2.5/4.0, T3 5.0/8.0);</li>
 *   <li>no string value hashes to a blocked digest.</li>
 * </ul>
 *
 * <p>The validator is pure and deterministic: it takes the parsed registry and the
 * blocked digest set as arguments, so tests can supply fixed inputs.
 */
public final class OntologyRegistryValidator {

    public static final int EXPECTED_ENTITY_COUNT = 86;
    public static final int EXPECTED_SLOT_COUNT = 13;

    private static final Pattern ENTITY_ID = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_ID = Pattern.compile("SLOT-\\d{2}");

    private OntologyRegistryValidator() {
    }

    /** Result of a validation run: empty errors means the registry is valid. */
    public record Result(List<String> errors) {
        public boolean valid() {
            return errors.isEmpty();
        }
    }

    /** Minimal structural view of one entity record. */
    public record Entity(String id, String tier, double baseWeight, double maxWeight, String slot) {
    }

    /** Minimal structural view of one slot record. */
    public record Slot(String id, String label) {
    }

    /** Minimal structural view of the whole registry. */
    public record Registry(List<Slot> slots, List<Entity> entities) {
    }

    public static Result validate(Registry registry, Set<String> blockedDigests) {
        List<String> errors = new ArrayList<>();

        validateSlots(registry.slots(), errors);
        validateEntities(registry.entities(), registry.slots(), errors);
        validateNoBlockedDigests(registry, blockedDigests, errors);

        return new Result(List.copyOf(errors));
    }

    private static void validateSlots(List<Slot> slots, List<String> errors) {
        if (slots.size() != EXPECTED_SLOT_COUNT) {
            errors.add("expected " + EXPECTED_SLOT_COUNT + " slots but found " + slots.size());
        }
        Set<String> seen = new HashSet<>();
        for (Slot slot : slots) {
            if (slot.id() == null || !SLOT_ID.matcher(slot.id()).matches()) {
                errors.add("malformed slot id: " + slot.id());
                continue;
            }
            if (!seen.add(slot.id())) {
                errors.add("duplicate slot id: " + slot.id());
            }
        }
        for (int i = 0; i < EXPECTED_SLOT_COUNT; i++) {
            String expected = String.format("SLOT-%02d", i);
            if (!seen.contains(expected)) {
                errors.add("missing slot id: " + expected);
            }
        }
    }

    private static void validateEntities(List<Entity> entities, List<Slot> slots, List<String> errors) {
        if (entities.size() != EXPECTED_ENTITY_COUNT) {
            errors.add("expected " + EXPECTED_ENTITY_COUNT + " entities but found " + entities.size());
        }

        Set<String> knownSlots = new HashSet<>();
        for (Slot slot : slots) {
            knownSlots.add(slot.id());
        }

        Set<String> seen = new HashSet<>();
        for (Entity entity : entities) {
            if (entity.id() == null || !ENTITY_ID.matcher(entity.id()).matches()) {
                errors.add("malformed entity id: " + entity.id());
                continue;
            }
            if (!seen.add(entity.id())) {
                errors.add("duplicate entity id: " + entity.id());
            }
            validateEntityFields(entity, knownSlots, errors);
        }

        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String expected = String.format("ENT-%03d", i);
            if (!seen.contains(expected)) {
                errors.add("missing entity id: " + expected);
            }
        }
    }

    private static void validateEntityFields(Entity entity, Set<String> knownSlots, List<String> errors) {
        String tier = entity.tier();
        if (tier == null) {
            errors.add("entity " + entity.id() + " has no tier");
            return;
        }
        double expectedBase;
        double expectedMax;
        switch (tier) {
            case "T1" -> {
                expectedBase = 1.0;
                expectedMax = 1.5;
            }
            case "T2" -> {
                expectedBase = 2.5;
                expectedMax = 4.0;
            }
            case "T3" -> {
                expectedBase = 5.0;
                expectedMax = 8.0;
            }
            default -> {
                errors.add("entity " + entity.id() + " has unknown tier: " + tier);
                return;
            }
        }
        if (Double.compare(entity.baseWeight(), expectedBase) != 0) {
            errors.add("entity " + entity.id() + " baseWeight " + entity.baseWeight()
                    + " does not match tier " + tier + " (expected " + expectedBase + ")");
        }
        if (Double.compare(entity.maxWeight(), expectedMax) != 0) {
            errors.add("entity " + entity.id() + " maxWeight " + entity.maxWeight()
                    + " does not match tier " + tier + " (expected " + expectedMax + ")");
        }
        if (entity.slot() == null || !knownSlots.contains(entity.slot())) {
            errors.add("entity " + entity.id() + " references unknown slot: " + entity.slot());
        }
    }

    private static void validateNoBlockedDigests(Registry registry, Set<String> blockedDigests, List<String> errors) {
        if (blockedDigests == null || blockedDigests.isEmpty()) {
            return;
        }
        for (String value : collectStrings(registry)) {
            String digest = sha256Hex(value);
            if (blockedDigests.contains(digest)) {
                errors.add("blocked digest match for value with sha256 " + digest);
            }
        }
    }

    private static List<String> collectStrings(Registry registry) {
        List<String> values = new ArrayList<>();
        for (Slot slot : registry.slots()) {
            if (slot.id() != null) {
                values.add(slot.id());
            }
            if (slot.label() != null) {
                values.add(slot.label());
            }
        }
        for (Entity entity : registry.entities()) {
            if (entity.id() != null) {
                values.add(entity.id());
            }
            if (entity.tier() != null) {
                values.add(entity.tier());
            }
            if (entity.slot() != null) {
                values.add(entity.slot());
            }
        }
        return values;
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM specification", e);
        }
    }
}
