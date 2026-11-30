package com.example.registry;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class EntityRegistryControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() throws Exception {
        String json = """
                {
                  "entities": [
                    {"code":"ENT-042","slot":"SLOT-ALPHA","tier":"T3","base_weight":5.0,"max_weight":8.0,"metadata":{"kind":"core"}},
                    {"code":"ENT-043","slot":"SLOT-ALPHA","tier":"T2","base_weight":2.5,"max_weight":4.0,"metadata":{"kind":"support"}}
                  ]
                }
                """;
        EntityRegistryService service = new EntityRegistryService(new ObjectMapper().readTree(json));
        mockMvc = MockMvcBuilders.standaloneSetup(new EntityRegistryController(service)).build();
    }

    @Test
    void knownCodeReturnsSlotAndNoRealName() throws Exception {
        mockMvc.perform(get("/api/registry/codes/ENT-042"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ENT-042"))
                .andExpect(jsonPath("$.slot").value("SLOT-ALPHA"))
                .andExpect(jsonPath("$.real_name").doesNotExist());
    }

    @Test
    void malformedCodeReturnsCoded400() throws Exception {
        mockMvc.perform(get("/api/registry/codes/not-a-code"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("ERR_REGISTRY_MALFORMED_CODE"));
    }

    @Test
    void unknownCodeReturnsCoded404() throws Exception {
        mockMvc.perform(get("/api/registry/codes/ENT-999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ERR_REGISTRY_UNKNOWN_CODE"));
    }

    @Test
    void slotReturnsStableOrder() throws Exception {
        mockMvc.perform(get("/api/registry/slots/SLOT-ALPHA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codes[0]").value("ENT-042"))
                .andExpect(jsonPath("$.codes[1]").value("ENT-043"));
    }

    @Test
    void unknownSlotReturnsCoded404() throws Exception {
        mockMvc.perform(get("/api/registry/slots/SLOT-OMEGA"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ERR_REGISTRY_UNKNOWN_SLOT"));
    }
}
