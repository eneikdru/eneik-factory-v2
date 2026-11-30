package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the ontology entity registry migration creates the expected storage
 * shape and enforces coded-identifier constraints at the database layer.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1", "sa", "");
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void migrationCreatesRegistryTableWithCodedConstraints() throws SQLException, IOException {
        applyMigration();

        try (Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                            + "WHERE TABLE_NAME = 'ONTOLOGY_ENTITY_REGISTRY'")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1), "registry table must exist after migration");
            }

            statement.executeUpdate(
                    "INSERT INTO ontology_entity_registry "
                            + "(entity_code, slot_code, base_weight, max_weight, catalogue_source) "
                            + "VALUES ('ENT-001', 'SLOT-00', 5.000, 8.000, 'ONTOLOGY_ENTITIES.json')");

            try (ResultSet rs = statement.executeQuery(
                    "SELECT entity_code, slot_code FROM ontology_entity_registry")) {
                assertTrue(rs.next());
                assertEquals("ENT-001", rs.getString("entity_code"));
                assertEquals("SLOT-00", rs.getString("slot_code"));
            }
        }
    }

    @Test
    void migrationRejectsFreeTextInCodedFields() throws SQLException, IOException {
        applyMigration();

        try (Statement statement = connection.createStatement()) {
            boolean rejected = false;
            try {
                statement.executeUpdate(
                        "INSERT INTO ontology_entity_registry "
                                + "(entity_code, slot_code, base_weight, max_weight, catalogue_source) "
                                + "VALUES ('Some Real Name', 'SLOT-00', 1.000, 1.500, 'ONTOLOGY_ENTITIES.json')");
            } catch (SQLException expected) {
                rejected = true;
            }
            assertTrue(rejected, "free text in entity_code must be rejected by the CHECK constraint");
        }
    }

    @Test
    void migrationIsIdempotentOnReapply() throws SQLException, IOException {
        applyMigration();
        applyMigration();

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES "
                                + "WHERE TABLE_NAME = 'ONTOLOGY_ENTITY_REGISTRY'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    private void applyMigration() throws SQLException, IOException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private String readMigration() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the test classpath: " + MIGRATION);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
