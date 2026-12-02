package com.eneik.factory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * Targeted falsification harness for main-branch runtime configuration,
 * migration packaging, and static inspector resource invariants.
 */
class MainBranchTestSuite {

    private static final String APPLICATION_PROPERTIES = "application.properties";
    private static final String EVIDENCE_MIGRATION =
            "db/migration/V20261129223435304__evidence_pool_dispatch_and_ab_outcome.sql";

    private Properties loadProperties() throws IOException {
        Properties props = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(APPLICATION_PROPERTIES)) {
            assertNotNull(in, "Missing classpath resource: " + APPLICATION_PROPERTIES);
            props.load(in);
        }
        return props;
    }

    private String readResource(String path) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing classpath resource: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void requireProperty(Properties props, String key, String expected) {
        String actual = props.getProperty(key);
        assertNotNull(actual, "Missing required property: " + key);
        assertEquals(expected, actual, "Unexpected value for property: " + key);
    }

    @Test
    void applicationPropertiesDeclareFlywayAndDatasourceContract() throws IOException {
        Properties props = loadProperties();
        requireProperty(props, "spring.application.name", "eneik-factory-v2");
        requireProperty(props, "spring.datasource.driver-class-name", "org.postgresql.Driver");
        requireProperty(props, "spring.flyway.enabled", "true");
        requireProperty(props, "spring.flyway.locations", "classpath:db/migration");
        requireProperty(props, "spring.flyway.baseline-on-migrate", "false");
        requireProperty(props, "spring.flyway.validate-on-migrate", "true");
    }

    @Test
    void evidenceMigrationResourceIsPresentOnClasspath() throws IOException {
        String sql = readResource(EVIDENCE_MIGRATION);
        assertFalse(sql.isBlank(), "Evidence migration must not be blank");
        assertTrue(sql.contains("pool_dispatch_evidence"), "Expected pool_dispatch_evidence table");
        assertTrue(sql.contains("ab_run_outcome"), "Expected ab_run_outcome table");
    }

    @Test
    void staticInspectorAssetsArePresentOnClasspath() throws IOException {
        List<String> assets = List.of(
                "static/index.html",
                "static/inspector/index.html",
                "static/inspector/inspector.css",
                "static/inspector/inspector.js"
        );
        for (String asset : assets) {
            String content = readResource(asset);
            assertFalse(content.isBlank(), "Static asset must not be blank: " + asset);
        }
    }

    @Test
    void falsificationRejectsMissingOrTamperedProperty() throws IOException {
        Properties tampered = loadProperties();
        tampered.setProperty("spring.flyway.validate-on-migrate", "false");
        assertThrows(
                AssertionError.class,
                () -> requireProperty(tampered, "spring.flyway.validate-on-migrate", "true"),
                "Falsification check must fail when Flyway validation is disabled"
        );

        tampered.remove("spring.flyway.enabled");
        assertThrows(
                AssertionError.class,
                () -> requireProperty(tampered, "spring.flyway.enabled", "true"),
                "Falsification check must fail when a required property is absent"
        );
    }
}
