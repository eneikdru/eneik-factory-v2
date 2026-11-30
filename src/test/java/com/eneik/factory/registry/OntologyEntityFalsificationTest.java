package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.ontology.registry.OntologyEntity;
import org.junit.jupiter.api.Test;

/**
 * Falsification tests for the ontology entity weight model.
 *
 * <p>The effective weight is a double here, so comparisons use an explicit
 * tolerance rather than raw ordering against a JSON-derived value.
 */
class OntologyEntityFalsificationTest {

    private static final double EPSILON = 1e-9;

    @Test
    void t1CeilingHoldsUnderExtremeMultipliers() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-01", 1.0d, 1.5d);
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1_000_000.0d};
        for (double multiplier : multipliers) {
            double effective = t1.effectiveWeight(multiplier);
            assertTrue(effective <= 1.5d + EPSILON,
                    "T1 must never exceed 1.5, got " + effective + " at " + multiplier);
        }
    }

    @Test
    void negativeMultiplierIsRejected() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-01", 1.0d, 1.5d);
        assertThrows(IllegalArgumentException.class, () -> t1.effectiveWeight(-1.0d));
    }

    @Test
    void nanMultiplierIsRejected() {
        OntologyEntity t1 = new OntologyEntity("ENT-001", "SLOT-01", 1.0d, 1.5d);
        assertThrows(IllegalArgumentException.class, () -> t1.effectiveWeight(Double.NaN));
    }

    @Test
    void effectiveWeightEqualsBaseTimesMultiplierBelowCeiling() {
        OntologyEntity t2 = new OntologyEntity("ENT-002", "SLOT-02", 2.5d, 4.0d);
        assertEquals(2.5d * 0.5d, t2.effectiveWeight(0.5d), EPSILON);
    }
}
