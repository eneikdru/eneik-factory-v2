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
    void getAllTiersReturnsGroupedAndSortedReadModels() throws Exception {
        Map<Tier, TierWeightView> grouped = new EnumMap<>(Tier.class);
        grouped.put(Tier.T3, new TierWeightView(Tier.T3, List.of(
                new WeightedEntity("ENT-001", Tier.T3, 7.5d),
                new WeightedEntity("ENT-002", Tier.T3, 5.0d))));
        grouped.put(Tier.T2, new TierWeightView(Tier.T2, List.of(
                new WeightedEntity("ENT-042", Tier.T2, 3.25d))));
        grouped.put(Tier.T1, new TierWeightView(Tier.T1, List.of()));

        when(service.viewForAllTiers()).thenReturn(grouped);

        mockMvc.perform(get("/api/v1/weights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tiers", hasSize(3)))
                .andExpect(jsonPath("$.tiers[0].tier").value("T3"))
                .andExpect(jsonPath("$.tiers[0].items", hasSize(2)))
                .andExpect(jsonPath("$.tiers[0].items[0].entity_id").value("ENT-001"))
                .andExpect(jsonPath("$.tiers[0].items[0].effective_weight").value(closeTo(7.5d, 1e-9)))
                .andExpect(jsonPath("$.tiers[0].items[1].entity_id").value("ENT-002"))
                .andExpect(jsonPath("$.tiers[0].items[1].effective_weight").value(closeTo(5.0d, 1e-9)))
                .andExpect(jsonPath("$.tiers[1].tier").value("T2"))
                .andExpect(jsonPath("$.tiers[1].items[0].effective_weight").value(closeTo(3.25d, 1e-9)))
                .andExpect(jsonPath("$.tiers[2].tier").value("T1"))
                .andExpect(jsonPath("$.tiers[2].items", hasSize(0)));
    }

    @Test
    void getEmptyTierEchoesTierWithEmptyItems() throws Exception {
        when(service.viewForTier("T2"))
                .thenReturn(new TierWeightView(Tier.T2, List.of()));

        mockMvc.perform(get("/api/v1/weights").param("tier", "T2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("T2"))
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void getUnknownTierReturns400ContractError() throws Exception {
        when(service.viewForTier("T4"))
                .thenThrow(new UnknownTierException("T4"));

        mockMvc.perform(get("/api/v1/weights").param("tier", "T4"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_TIER"))
                .andExpect(jsonPath("$.field").value("tier"));
    }
}
