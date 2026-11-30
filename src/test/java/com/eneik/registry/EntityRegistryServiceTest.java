package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

class EntityRegistryServiceTest {

    private static WeightTierTable canonicalTiers() {
        return WeightTierTable.of(List.of(
                new WeightTier("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
                new WeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                new WeightTier("T3", new BigDecimal("5.0"), new BigDecimal("8.0"))));
    }

    @Test
    void everyEntityCarriesTierBaseAndMaxFromTierTable() {
        EntityRegistryService service = EntityRegistryService.load(canonicalTiers(), List.of(
                new EntityRegistryService.EntityDeclaration("core.requirement", "T3", null, null),
                new EntityRegistryService.EntityDeclaration("core.task", "T2", null, null),
                new EntityRegistryService.EntityDeclaration("core.note", "T1", null, null)));

        assertEquals(new BigDecimal("5.0"), service.require("core.requirement").baseWeight());
        assertEquals(new BigDecimal("8.0"), service.require("core.requirement").maxWeight());
        assertEquals(new BigDecimal("2.5"), service.require("core.task").baseWeight());
        assertEquals(new BigDecimal("4.0"), service.require("core.task").maxWeight());
        assertEquals(new BigDecimal("1.0"), service.require("core.note").baseWeight());
        assertEquals(new BigDecimal("1.5"), service.require("core.note").maxWeight());
    }

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() {
        EntityRegistryService service = EntityRegistryService.load(canonicalTiers(), List.of(
                new EntityRegistryService.EntityDeclaration("core.note", "T1", null, null)));
        RegisteredEntity note = service.require("core.note");
        BigDecimal ceiling = new BigDecimal("1.5");
        for (String multiplier : List.of("0.5", "1", "1.5", "2", "10", "1000")) {
            BigDecimal effective = note.effectiveWeight(new BigDecimal(multiplier));
            assertTrue(effective.compareTo(ceiling) <= 0,
                    "T1 exceeded ceiling at multiplier " + multiplier + ": " + effective);
        }
    }

    @Test
    void unknownTierFailsNamingEntityCodeOnly() {
        RegistryValidationException ex = assertThrows(RegistryValidationException.class, () ->
                EntityRegistryService.load(canonicalTiers(), List.of(
                        new EntityRegistryService.EntityDeclaration("core.mystery", "T9", null, null))));
        assertEquals("core.mystery", ex.entityCode());
        assertTrue(ex.getMessage().contains("core.mystery"));
    }

    @Test
    void baseAboveMaxFailsNamingEntityCodeOnly() {
        RegistryValidationException ex = assertThrows(RegistryValidationException.class, () ->
                EntityRegistryService.load(canonicalTiers(), List.of(
                        new EntityRegistryService.EntityDeclaration("core.broken", "T2",
                                new BigDecimal("9.0"), new BigDecimal("4.0")))));
        assertEquals("core.broken", ex.entityCode());
    }

    @Test
    void contradictingTierTableFailsStartupValidation() {
        WeightTierTable broken = WeightTierTable.of(List.of(
                new WeightTier("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
                new WeightTier("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
                new WeightTier("T3", new BigDecimal("1.0"), new BigDecimal("2.0"))));
        assertThrows(IllegalStateException.class, broken::validateAtStartup);
    }
}
