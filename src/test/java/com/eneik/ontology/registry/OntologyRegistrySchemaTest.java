package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Schema-level verification for the coded ontology entity registry.
 *
 * <p>Asserts the storage invariants that make the JTBD true: every downstream lookup works on
 * ENT-xxx codes bound to SLOT-xx, and no real name can be persisted because no such column
 * exists. Runs against an in-memory H2 database loaded with the real migration file, so the
 * test fails if the migration and the registry model ever drift apart.
 */
class OntologyRegistrySchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        applyMigration(connection);
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void migrationDefinesCodedEntityTableWithCodeAndSlotColumns() throws SQLException {
        List<String> columns = columnNames("ontology_entity");
        assertTrue(columns.contains("code"), "registry must key on the ENT-xxx code");
        assertTrue(columns.contains("slot"), "registry must bind each code to a SLOT-xx");
        assertFalse(
                columns.stream().anyMatch(c -> c.equalsIgnoreCase("name") || c.equalsIgnoreCase("real_name")),
                "no real-name column may exist in the coded registry");
    }

    @Test
    void codeColumnIsUniqueSoReingestionCannotDuplicate() throws SQLException {
        insert("ENT-001", "SLOT-00");
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-00"));
        assertEquals(1, count());
    }

    @Test
    void slotMustBeOneOfTheDeclaredSlots() throws SQLException {
        insert("ENT-002", "SLOT-12");
        assertThrows(SQLException.class, () -> insert("ENT-003", "SLOT-99"));
        assertEquals(1, count());
    }

    @Test
    void codeMustMatchEntPattern() throws SQLException {
        insert("ENT-004", "SLOT-01");
        assertThrows(SQLException.class, () -> insert("free text name", "SLOT-01"));
        assertEquals(1, count());
    }

    @Test
    void queryBySlotReturnsCodesInDeterministicOrder() throws SQLException {
        insert("ENT-010", "SLOT-03");
        insert("ENT-002", "SLOT-03");
        insert("ENT-007", "SLOT-03");
        insert("ENT-001", "SLOT-04");

        List<String> codes = new ArrayList<>();
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "SELECT code FROM ontology_entity WHERE slot = ? ORDER BY code ASC")) {
            statement.setString(1, "SLOT-03");
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-002", "ENT-007", "ENT-010"), codes);
    }

    private void insert(String code, String slot) throws SQLException {
        try (PreparedStatement statement =
                connection.prepareStatement(
                        "INSERT INTO ontology_entity (code, slot) VALUES (?, ?)")) {
            statement.setString(1, code);
            statement.setString(2, slot);
            statement.executeUpdate();
        }
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private List<String> columnNames(String table) throws SQLException {
        List<String> names = new ArrayList<>();
        try (ResultSet rs = connection.getMetaData().getColumns(null, null, table.toUpperCase(), null)) {
            while (rs.next()) {
                names.add(rs.getString("COLUMN_NAME").toLowerCase());
            }
        }
        assertFalse(names.isEmpty(), "table " + table + " must exist after migration");
        return names;
    }

    private static void applyMigration(Connection connection) throws IOException, SQLException {
        String sql;
        try (InputStream in = OntologyRegistrySchemaTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION)) {
            assertNotNull(in, "migration resource must be on the classpath: " + MIGRATION);
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (Statement statement = connection.createStatement()) {
            for (String part : sql.split(";")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }
}
