package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Verifies the coded ontology entity registry schema defined by
 * V20261129231506472__create_ontology_entity_registry.sql.
 *
 * <p>The schema is the source of truth for the invariants of this slice:
 * unique ENT-xxx codes, slot binding to SLOT-00..SLOT-12, and idempotent
 * re-ingestion. These are proven here against an in-memory H2 database so
 * that a regression in the migration fails a focused test rather than a
 * downstream lookup.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String MIGRATION =
            "db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        applyMigration();
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void applyMigration() throws IOException, SQLException {
        String sql = readMigration();
        try (Statement statement = connection.createStatement()) {
            for (String statementText : splitStatements(sql)) {
                if (!statementText.isBlank()) {
                    statement.execute(statementText);
                }
            }
        }
    }

    private static String readMigration() throws IOException {
        try (InputStream in = OntologyEntityRegistrySchemaTest.class
                .getClassLoader()
                .getResourceAsStream(MIGRATION)) {
            if (in == null) {
                throw new IOException("Migration not found on classpath: " + MIGRATION);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> splitStatements(String sql) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--") || trimmed.isEmpty()) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                statements.add(current.toString());
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            statements.add(current.toString());
        }
        return statements;
    }

    private void insert(String code, String slot) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity (code, slot) VALUES (?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.executeUpdate();
        }
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Test
    void acceptsEightySixUniqueCodesBoundToSlots() throws SQLException {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            insert(code, slot);
        }
        assertEquals(86, count());
    }

    @Test
    void rejectsDuplicateCode() throws SQLException {
        insert("ENT-001", "SLOT-00");
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01"));
        assertEquals(1, count());
    }

    @Test
    void rejectsSlotOutsideKnownRange() throws SQLException {
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-13"));
        assertEquals(0, count());
    }

    @Test
    void rejectsFreeTextInCodedField() throws SQLException {
        assertThrows(SQLException.class, () -> insert("Acme Corp", "SLOT-00"));
        assertEquals(0, count());
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        insert("ENT-001", "SLOT-00");
        insert("ENT-002", "SLOT-01");
        int before = count();

        try (PreparedStatement ps = connection.prepareStatement(
                "MERGE INTO ontology_entity (code, slot) KEY (code) VALUES (?, ?)")) {
            ps.setString(1, "ENT-001");
            ps.setString(2, "SLOT-00");
            ps.executeUpdate();
            ps.setString(1, "ENT-002");
            ps.setString(2, "SLOT-01");
            ps.executeUpdate();
        }

        assertEquals(before, count());
    }

    @Test
    void queryBySlotReturnsStableOrder() throws SQLException {
        insert("ENT-003", "SLOT-02");
        insert("ENT-001", "SLOT-02");
        insert("ENT-002", "SLOT-02");

        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT code FROM ontology_entity WHERE slot = ? ORDER BY code")) {
            ps.setString(1, "SLOT-02");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
        assertTrue(codes.size() == 3);
    }
}
