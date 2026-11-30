package com.eneik.registry;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RegistryControllerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        EntityRegistry registry = EntityRegistry.load(
                RegistryConfiguration.REGISTRY_RESOURCE, new ObjectMapper());
        RegistryLookupService service = new RegistryLookupService(registry);
        mockMvc = MockMvcBuilders.standaloneSetup(new RegistryController(service)).build();
    }

    @Test
    void resolvesCodeWithoutRealNameField() throws Exception {
        mockMvc.perform(get("/api/registry/codes/ENT-042"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ENT-042"))
                .andExpect(jsonPath("$.slot").value("T3"))
                .andExpect(jsonPath("$.realName").doesNotExist())
                .andExpect(jsonPath("$.name").doesNotExist());
    }

    @Test
    void unknownCodeReturnsCoded404() throws Exception {
        mockMvc.perform(get("/api/registry/codes/ENT-999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("REGISTRY_CODE_NOT_FOUND"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void malformedCodeReturnsCoded400() throws Exception {
        mockMvc.perform(get("/api/registry/codes/not-a-code"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("REGISTRY_CODE_MALFORMED"));
    }

    @Test
    void slotReturnsStableMemberOrder() throws Exception {
        mockMvc.perform(get("/api/registry/slots/T3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0]").value("ENT-042"))
                .andExpect(jsonPath("$.members[1]").value("ENT-043"))
                .andExpect(jsonPath("$.members[2]").value("ENT-044"));
    }
}
