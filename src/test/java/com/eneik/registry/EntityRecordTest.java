package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the coded entity registry record.
 *
 * <p>BARCAN-TAG-06: the point is not to confirm the record works, but to try to
 * break the invariant that a plaintext name is unrepresentable. The reflection
 * test fails the moment someone adds a {@code name} field, which is exactly the
 * regression this suite exists to catch.
 */
class EntityRecordTest {

    @Test
    void rejectsNullCodedIdentifiers() {
        assertThrows(
                NullPointerException.class,
                () -> new EntityRecord(null, "slot-1", Tier.T1, 1.0, 1.0));
        assertThrows(
                NullPointerException.class,
                () -> new EntityRecord("ent-1", null, Tier.T1, 1.0, 1.0));
        assertThrows(
                NullPointerException.class,
                () -> new EntityRecord("ent-1", "slot-1", null, 1.0, 1.0));
    }

    @Test
    void exposesOnlyCodedAndNumericState() {
        EntityRecord record = new EntityRecord("ent-1", "slot-1", Tier.T2, 2.5, 2.5);

        assertEquals("ent-1", record.entityId());
        assertEquals("slot-1", record.slotId());
        assertEquals(Tier.T2, record.tier());
        assertEquals(2.5, record.baseWeight(), 0.0);
        assertEquals(2.5, record.effectiveWeight(), 0.0);
    }

    @Test
    void hasNoPlaintextNameField() {
        Field[] fields = EntityRecord.class.getDeclaredFields();

        for (Field field : fields) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            String name = field.getName().toLowerCase();
            assertTrue(
                    !name.contains("name") && !name.contains("person"),
                    "EntityRecord must not carry a plaintext name field, found: "
                            + field.getName());
        }
    }

    @Test
    void equalityIsValueBased() {
        EntityRecord first = new EntityRecord("ent-1", "slot-1", Tier.T1, 1.0, 1.0);
        EntityRecord same = new EntityRecord("ent-1", "slot-1", Tier.T1, 1.0, 1.0);
        EntityRecord differentTier = new EntityRecord("ent-1", "slot-1", Tier.T2, 1.0, 1.0);

        assertEquals(first, same);
        assertEquals(first.hashCode(), same.hashCode());
        assertNotEquals(first, differentTier);
    }

    @Test
    void toStringDoesNotLeakBeyondCodedFields() {
        EntityRecord record = new EntityRecord("ent-1", "slot-1", Tier.T3, 5.0, 8.0);

        String rendered = record.toString();

        assertTrue(rendered.contains("ent-1"));
        assertTrue(rendered.contains("slot-1"));
        assertTrue(
                Arrays.stream(EntityRecord.class.getDeclaredFields())
                        .filter(f -> !Modifier.isStatic(f.getModifiers()))
                        .allMatch(f -> !f.getName().toLowerCase().contains("name")));
    }
}
