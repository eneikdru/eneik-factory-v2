package com.eneik.registry;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the immutable registry from the ontology JSON resource.
 */
@Configuration
public class RegistryConfiguration {

    static final String REGISTRY_RESOURCE = "/factory-2.0/ONTOLOGY_ENTITIES.json";

    @Bean
    public EntityRegistry entityRegistry(ObjectMapper objectMapper) {
        return EntityRegistry.load(REGISTRY_RESOURCE, objectMapper);
    }
}
