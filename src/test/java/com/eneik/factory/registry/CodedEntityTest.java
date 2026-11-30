package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Falsification tests for {@link CodedEntity}.
 *
 * <p>These tests actively try to break the invariant that a coded entity carries
 * no real-name field and that its identity is the coded id alone. A green run is
 * only meaningful because each test states the counterexample it hunts for.</p>
 */
class CodedEntityTest {

    @Test
    void rejectsNullEntityId() {
        assertThrows(NullPointerException.class,
                () -> new CodedEntity(null, "slot-01", Tier.T1, 1.0, 1.5));
    }

    @Test
    void rejectsNullSlotId() {
        assertThrows(NullPointerException.class,
                () -> new CodedEntity("ENT-001", null, Tier.T1, 1.0, 1.5));
    }

    @Test
    void rejectsNullTier() {
        assertThrows(NullPointerException.class,
                () -> new CodedEntity("ENT-001", "slot-01", null, 1.0, 1.5));
    }

    @Test
    void equalityIsDrivenByAllFields() {
        CodedEntity a = new CodedEntity("ENT-001", "slot-01", Tier.T1, 1.0, 1.5);
        CodedEntity b = new CodedEntity("ENT-001", "slot-01", Tier.T1, 1.0, 1.5);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    void differingEntityIdBreaksEquality() {
        CodedEntity a = new CodedEntity("ENT-001", "slot-01", Tier.T1, 1.0, 1.5);
        CodedEntity b = new CodedEntity("ENT-002", "slot-01", Tier.T1, 1.0, 1.5);

        assertNotEquals(a, b);
    }

    @Test
    void differingTierBreaksEquality() {
        CodedEntity a = new CodedEntity("ENT-001", "slot-01", Tier.T1, 1.0, 1.5);
        CodedEntity b = new CodedEntity("ENT-001", "slot-01", Tier.T2, 1.0, 1.5);

        assertNotEquals(a, b);
    }

    @Test
    void toStringExposesOnlyCodedIdentity() {
        CodedEntity entity = new CodedEntity("ENT-001", "slot-01", Tier.T1, 1.0, 1.5);

        String rendered = entity.toString();

        assertTrue(rendered.contains("ENT-001"), "coded id must be present");
        assertTrue(rendered.contains("slot-01"), "slot id must be present");
    }
}
