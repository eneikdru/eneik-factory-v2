package com.eneik.factory.weights;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(WeightReadModelController.class)
class WeightReadModelControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WeightReadModelService service;

    @Test
    void listWeightsWithoutTierReturnsGroupedSortedTiers() throws Exception {
        Map<Tier, TierWeightView> grouped = new EnumMap<>(Tier.class);
        grouped.put(Tier.T1, new TierWeightView(Tier.T1, List.of(
                new WeightedEntity("ENT-001", Tier.T1, 1.5))));
        grouped.put(Tier.T2, new TierWeightView(Tier.T2, List.of(
                new WeightedEntity("ENT-010", Tier.T2, 3.5))));
        grouped.put(Tier.T3, new TierWeightView(Tier.T3, List.of(
                new WeightedEntity("ENT-021", Tier.T3, 7.5),
                new WeightedEntity("ENT-020", Tier.T3, 5.0))));
        when(service.viewForAllTiers()).thenReturn(grouped);

        mockMvc.perform(get("/api/v1/weights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers.T3.entities", hasSize(2)))
                .andExpect(jsonPath("$.tiers.T3.entities[0].entityId").value("ENT-021"))
                .andExpect(jsonPath("$.tiers.T3.entities[0].effectiveWeight").value(closeTo(7.5, 1e-9)))
                .andExpect(jsonPath("$.tiers.T3.entities[1].effectiveWeight").value(closeTo(5.0, 1e-9)))
                .andExpect(jsonPath("$.tiers.T2.entities[0].effectiveWeight").value(closeTo(3.5, 1e-9)))
                .andExpect(jsonPath("$.tiers.T1.entities[0].effectiveWeight").value(closeTo(1.5, 1e-9)));
    }

    @Test
    void listWeightsWithEmptyTierReturnsEmptyEntitiesAndEchoesTier() throws Exception {
        when(service.viewForTier("T2")).thenReturn(new TierWeightView(Tier.T2, List.of()));

        mockMvc.perform(get("/api/v1/weights").param("tier", "T2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("T2"))
                .andExpect(jsonPath("$.entities", hasSize(0)));
    }

    @Test
    void listWeightsWithUnknownTierReturnsContractualBadRequest() throws Exception {
        when(service.viewForTier("T4")).thenThrow(new UnknownTierException("T4"));

        mockMvc.perform(get("/api/v1/weights").param("tier", "T4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_TIER"))
                .andExpect(jsonPath("$.field").value("tier"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }
}
