package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class EntityRegistryTest {

    private static TierTable canonicalTable() {
        return TierTable.of(Arrays.asList(
                new TierWeight("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
                new TierWeight("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                new TierWeight("T3", new BigDecimal("5.0"), new BigDecimal("8.0"))));
    }

    @Test
    void everyEntityCarriesTierAndWeights() {
        EntityRegistry registry = EntityRegistry.load(canonicalTable(), Arrays.asList(
                new EntityDefinition("alpha", "T1"),
                new EntityDefinition("beta", "T2"),
                new EntityDefinition("gamma", "T3")));
        assertEquals(3, registry.size());
        assertEquals("T1", registry.require("alpha").tierCode());
        assertEquals(0, registry.require("alpha").baseWeight().compareTo(new BigDecimal("1.0")));
        assertEquals(0, registry.require("alpha").maxWeight().compareTo(new BigDecimal("1.5")));
        assertEquals("T3", registry.require("gamma").tierCode());
        assertEquals(0, registry.require("gamma").baseWeight().compareTo(new BigDecimal("5.0")));
        assertEquals(0, registry.require("gamma").maxWeight().compareTo(new BigDecimal("8.0")));
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        RegistryValidationException error = assertThrows(RegistryValidationException.class,
                () -> EntityRegistry.load(canonicalTable(), Arrays.asList(
                        new EntityDefinition("delta", "T9"))));
        assertEquals("delta", error.entityCode());
    }

    @Test
    void duplicateEntityCodeFailsDeterministically() {
        RegistryValidationException error = assertThrows(RegistryValidationException.class,
                () -> EntityRegistry.load(canonicalTable(), Arrays.asList(
                        new EntityDefinition("epsilon", "T1"),
                        new EntityDefinition("epsilon", "T2"))));
        assertEquals("epsilon", error.entityCode());
    }
}
