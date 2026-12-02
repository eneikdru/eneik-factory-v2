package com.eneik.factory.weights;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class WeightReadModelControllerTest {

    private static final class InMemoryRepository implements WeightedEntityRepository {

        private final Map<Tier, List<WeightedEntity>> byTier = new EnumMap<>(Tier.class);

        InMemoryRepository(List<WeightedEntity> entities) {
            for (Tier tier : Tier.values()) {
                byTier.put(tier, new ArrayList<>());
            }
            for (WeightedEntity entity : entities) {
                byTier.get(entity.tier()).add(entity);
            }
        }

        @Override
        public List<WeightedEntity> findByTier(Tier tier) {
            return new ArrayList<>(byTier.get(tier));
        }
    }

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        List<WeightedEntity> entities = List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.0d),
                new WeightedEntity("ENT-002", Tier.T1, 1.4d),
                new WeightedEntity("ENT-003", Tier.T2, 2.5d),
                new WeightedEntity("ENT-004", Tier.T2, 3.9d),
                new WeightedEntity("ENT-005", Tier.T3, 5.0d),
                new WeightedEntity("ENT-006", Tier.T3, 7.5d));
        WeightReadModelService service = new WeightReadModelService(new InMemoryRepository(entities));
        mockMvc = MockMvcBuilders
                .standaloneSetup(new WeightReadModelController(service))
                .setControllerAdvice(new WeightReadModelExceptionHandler())
                .build();
    }

    @Test
    void listsAllTiersGroupedAndSortedByEffectiveWeightDescending() throws Exception {
        mockMvc.perform(get("/v1/weights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers.length()").value(3))
                .andExpect(jsonPath("$.tiers[0].tier").value("T1"))
                .andExpect(jsonPath("$.tiers[0].entities[0].entity_id").value("ENT-002"))
                .andExpect(jsonPath("$.tiers[0].entities[1].entity_id").value("ENT-001"))
                .andExpect(jsonPath("$.tiers[1].tier").value("T2"))
                .andExpect(jsonPath("$.tiers[1].entities[0].entity_id").value("ENT-004"))
                .andExpect(jsonPath("$.tiers[1].entities[1].entity_id").value("ENT-003"))
                .andExpect(jsonPath("$.tiers[2].tier").value("T3"))
                .andExpect(jsonPath("$.tiers[2].entities[0].entity_id").value("ENT-006"))
                .andExpect(jsonPath("$.tiers[2].entities[1].entity_id").value("ENT-005"));
    }

    @Test
    void filtersToASingleTier() throws Exception {
        mockMvc.perform(get("/v1/weights").param("tier", "T2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers.length()").value(1))
                .andExpect(jsonPath("$.tiers[0].tier").value("T2"))
                .andExpect(jsonPath("$.tiers[0].entities.length()").value(2));
    }

    @Test
    void emptyTierEchoesTierWithEmptyCollection() throws Exception {
        WeightReadModelService service = new WeightReadModelService(
                new InMemoryRepository(List.of(new WeightedEntity("ENT-001", Tier.T3, 5.0d))));
        MockMvc emptyMvc = MockMvcBuilders
                .standaloneSetup(new WeightReadModelController(service))
                .setControllerAdvice(new WeightReadModelExceptionHandler())
                .build();

        emptyMvc.perform(get("/v1/weights").param("tier", "T1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers[0].tier").value("T1"))
                .andExpect(jsonPath("$.tiers[0].entities.length()").value(0));
    }

    @Test
    void unknownTierYields400WithContractErrorCode() throws Exception {
        mockMvc.perform(get("/v1/weights").param("tier", "T9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("unknown_tier"));
    }

    @Test
    void readsSingleEntityByCodedId() throws Exception {
        mockMvc.perform(get("/v1/weights/ENT-006"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entity_id").value("ENT-006"))
                .andExpect(jsonPath("$.tier").value("T3"))
                .andExpect(jsonPath("$.base_weight").value(5.0))
                .andExpect(jsonPath("$.max_weight").value(8.0))
                .andExpect(jsonPath("$.effective_weight").value(7.5));
    }

    @Test
    void unknownEntityYields404WithContractErrorCode() throws Exception {
        mockMvc.perform(get("/v1/weights/ENT-999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("entity_not_found"));
    }
}
