package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeightReadModelServiceTest {

    @Test
    void viewForAllTiersGroupsByTierAndSortsByEffectiveWeightDescending() {
        WeightedEntityRepository repository = mock(WeightedEntityRepository.class);
        when(repository.findByTier(Tier.T3)).thenReturn(List.of(
                new WeightedEntity("ENT-002", Tier.T3, 5.5d),
                new WeightedEntity("ENT-001", Tier.T3, 7.8d)));
        when(repository.findByTier(Tier.T2)).thenReturn(List.of(
                new WeightedEntity("ENT-020", Tier.T2, 3.0d),
                new WeightedEntity("ENT-010", Tier.T2, 3.0d),
                new WeightedEntity("ENT-030", Tier.T2, 3.9d)));
        when(repository.findByTier(Tier.T1)).thenReturn(List.of(
                new WeightedEntity("ENT-080", Tier.T1, 1.2d)));

        WeightReadModelService service = new WeightReadModelService(repository);
        Map<Tier, TierWeightView> grouped = service.viewForAllTiers();

        assertEquals(3, grouped.size());
        assertEquals(
                List.of("ENT-001", "ENT-002"),
                grouped.get(Tier.T3).entities().stream().map(WeightedEntity::entityId).toList());
        assertEquals(
                List.of("ENT-030", "ENT-010", "ENT-020"),
                grouped.get(Tier.T2).entities().stream().map(WeightedEntity::entityId).toList());
        assertEquals(
                List.of("ENT-080"),
                grouped.get(Tier.T1).entities().stream().map(WeightedEntity::entityId).toList());
    }

    @Test
    void viewForEmptyTierReturnsEmptyListWithTierEchoed() {
        WeightedEntityRepository repository = mock(WeightedEntityRepository.class);
        when(repository.findByTier(Tier.T2)).thenReturn(List.of());

        WeightReadModelService service = new WeightReadModelService(repository);
        TierWeightView view = service.viewForTier("t2");

        assertEquals(Tier.T2, view.tier());
        assertTrue(view.entities().isEmpty());
        verify(repository).findByTier(Tier.T2);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void viewForUnknownTierThrowsUnknownTierExceptionWithoutQueryingRepository() {
        WeightedEntityRepository repository = mock(WeightedEntityRepository.class);
        WeightReadModelService service = new WeightReadModelService(repository);

        UnknownTierException ex = assertThrows(
                UnknownTierException.class,
                () -> service.viewForTier("T4"));
        assertEquals("T4", ex.requestedTier());
        verifyNoMoreInteractions(repository);
    }
}
