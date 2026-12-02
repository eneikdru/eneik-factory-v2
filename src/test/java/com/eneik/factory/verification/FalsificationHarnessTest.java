package com.eneik.factory.verification;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic baseline falsification harness for repository configuration
 * and blind leak-guard artifacts.
 */
class FalsificationHarnessTest {

    @Test
    void applicationPropertiesDeclareExpectedFlywayBaseline() throws IOException {
        Properties props = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("application.properties")) {
            assertNotNull(in, "application.properties must be on the test classpath");
            props.load(in);
        }

        assertEquals("eneik-factory-v2", props.getProperty("spring.application.name"));
        assertEquals("true", props.getProperty("spring.flyway.enabled"));
        assertEquals("true", props.getProperty("spring.flyway.validate-on-migrate"));
    }

    @Test
    void entityLeakGuardAndOntologyArtifactsExist() {
        assertTrue(Files.isRegularFile(Path.of("scripts/entity_leak_guard.py")),
                "scripts/entity_leak_guard.py must exist");
        assertTrue(Files.isRegularFile(Path.of("docs/factory-2.0/blocked_hashes.json")),
                "docs/factory-2.0/blocked_hashes.json must exist");
        assertTrue(Files.isRegularFile(Path.of("docs/factory-2.0/ONTOLOGY_ENTITIES.json")),
                "docs/factory-2.0/ONTOLOGY_ENTITIES.json must exist");
    }
}
