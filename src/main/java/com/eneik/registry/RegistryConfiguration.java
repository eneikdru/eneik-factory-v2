package com.eneik.registry;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the read-only registry lookup service from its classpath resource. */
@Configuration
public class RegistryConfiguration {

    @Bean
    public RegistryLookupService registryLookupService() {
        return RegistryLookupService.fromClasspath("registry/ontology-entities.tsv");
    }
}
