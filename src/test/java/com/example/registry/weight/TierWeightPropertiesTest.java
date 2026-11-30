package com.example.registry.weight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TierWeightPropertiesTest {

    private static final double EPSILON = 1e-9d;

    private static TierWeightProperties withDefaults() {
        TierWeightProperties props = new TierWeightProperties();
        props.validate();
        return props;
    }

    @Test
    void canonicalTableMatchesAcceptanceCriteria() {
        TierWeightProperties props = withDefaults();

        assertEquals(5.0d, props.getTiers().get("T3").getBaseWeight(), EPSILON);
        assertEquals(8.0d, props.getTiers().get("T3").getMaxWeight(), EPSILON);
        assertEquals(2.5d, props.getTiers().get("T2").getBaseWeight(), EPSILON);
        assertEquals(4.0d, props.getTiers().get("T2").getMaxWeight(), EPSILON);
        assertEquals(1.0d, props.getTiers().get("T1").getBaseWeight(), EPSILON);
        assertEquals(1.5d, props.getTiers().get("T1").getMaxWeight(), EPSILON);
    }

    @Test
    void t1NeverExceedsHardCeilingUnderAnyMultiplier() {
        TierWeightProperties props = withDefaults();
        double[] multipliers = {0.0d, 0.5d, 1.0d, 1.5d, 2.0d, 10.0d, 1000.0d};
        for (double multiplier : multipliers) {
            double effective = props.effectiveWeight("T1", multiplier);
            assertTrue(effective <= 1.5d + EPSILON,
                    "T1 exceeded 1.5 at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void orderingIsStoredFact() {
        TierWeightProperties props = withDefaults();
        double t3 = props.effectiveWeight("T3", 1.0d);
        double t2 = props.effectiveWeight("T2", 1.0d);
        double t1 = props.effectiveWeight("T1", 1.0d);
        assertTrue(t3 > t2, "T3 must outrank T2");
        assertTrue(t2 > t1, "T2 must outrank T1");
    }

    @Test
    void contradictingConfigurationFailsValidationNamingOnlyTheTier() {
        TierWeightProperties props = new TierWeightProperties();
        Map<String, TierWeightProperties.TierWeight> tiers = new LinkedHashMap<>();
        tiers.put("T3", new TierWeightProperties.TierWeight(5.0d, 8.0d));
        tiers.put("T2", new TierWeightProperties.TierWeight(2.5d, 4.0d));
        tiers.put("T1", new TierWeightProperties.TierWeight(2.0d, 1.5d));
        props.setTiers(tiers);

        IllegalStateException ex = assertThrows(IllegalStateException.class, props::validate);
        assertEquals("Base weight mismatch for tier: T1", ex.getMessage());
    }

    @Test
    void unknownTierFailsValidationNamingOnlyTheTier() {
        TierWeightProperties props = new TierWeightProperties();
        Map<String, TierWeightProperties.TierWeight> tiers = new LinkedHashMap<>();
        tiers.put("T3", new TierWeightProperties.TierWeight(5.0d, 8.0d));
        tiers.put("T2", new TierWeightProperties.TierWeight(2.5d, 4.0d));
        tiers.put("T1", new TierWeightProperties.TierWeight(1.0d, 1.5d));
        tiers.put("T9", new TierWeightProperties.TierWeight(1.0d, 1.0d));
        props.setTiers(tiers);

        IllegalStateException ex = assertThrows(IllegalStateException.class, props::validate);
        assertEquals("Unknown tier code: T9", ex.getMessage());
    }

    @Test
    void effectiveWeightIsClampedByMax() {
        TierWeightProperties props = withDefaults();
        assertEquals(8.0d, props.effectiveWeight("T3", 100.0d), EPSILON);
        assertEquals(4.0d, props.effectiveWeight("T2", 100.0d), EPSILON);
        assertEquals(1.5d, props.effectiveWeight("T1", 100.0d), EPSILON);
    }
}
