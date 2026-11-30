package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Schema-level verification for the coded ontology entity registry.
 *
 * <p>Proves the storage contract required by the EWO-01 slice: entities are stored by
 * code only (ENT-xxx bound to SLOT-xx), codes are unique, slots are constrained to
 * SLOT-00..SLOT-12, no real-name column exists, and re-ingestion is idempotent.
 *
 * <p>Runs against an in-memory H2 database loaded with the real Flyway migration file
 * so the assertions track the shipped schema, not a hand-written copy.
 */
class OntologyEntityRegistrySchemaTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql");

    private static final Pattern ENT_CODE = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-(0[0-9]|1[0-2])");

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException, IOException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        assertTrue(Files.exists(MIGRATION), "migration file must exist: " + MIGRATION);
        String ddl = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String sql : splitStatements(ddl)) {
                statement.execute(sql);
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("DROP ALL OBJECTS");
            }
            connection.close();
        }
    }

    @Test
    void migrationDefinesCodedEntityTableWithoutRealNameColumn() throws SQLException {
        List<String> columns = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'ONTOLOGY_ENTITY'")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString(1).toLowerCase());
                }
            }
        }
        assertFalse(columns.isEmpty(), "ONTOLOGY_ENTITY table must be created by the migration");
        assertTrue(columns.contains("code"), "coded storage requires a 'code' column");
        assertTrue(columns.contains("slot"), "coded storage requires a 'slot' column");
        assertFalse(columns.contains("name"), "real names must never be persisted");
        assertFalse(columns.contains("real_name"), "real names must never be persisted");
    }

    @Test
    void codesAreUniqueAndSlotsAreBounded() throws SQLException {
        insert("ENT-001", "SLOT-00");
        insert("ENT-002", "SLOT-12");

        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01"),
                "duplicate ENT code must be rejected by a unique constraint");
        assertThrows(SQLException.class, () -> insert("ENT-003", "SLOT-13"),
                "slot outside SLOT-00..SLOT-12 must be rejected");
        assertThrows(SQLException.class, () -> insert("not-a-code", "SLOT-01"),
                "free text in a coded field must be rejected");
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        insert("ENT-001", "SLOT-00");
        insert("ENT-002", "SLOT-01");
        int firstCount = count();

        // Second ingestion run: upsert the same codes with the same slots.
        upsert("ENT-001", "SLOT-00");
        upsert("ENT-002", "SLOT-01");

        assertEquals(firstCount, count(), "re-ingestion must not create duplicate records");
        assertEquals("SLOT-00", slotOf("ENT-001"));
        assertEquals("SLOT-01", slotOf("ENT-002"));
    }

    @Test
    void slotQueryReturnsMembersInStableCodeOrder() throws SQLException {
        insert("ENT-003", "SLOT-05");
        insert("ENT-001", "SLOT-05");
        insert("ENT-002", "SLOT-05");

        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT code FROM ONTOLOGY_ENTITY WHERE slot = ? ORDER BY code ASC")) {
            ps.setString(1, "SLOT-05");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
        for (String code : codes) {
            assertTrue(ENT_CODE.matcher(code).matches(), "stored code must match ENT-xxx: " + code);
        }
    }

    private void insert(String code, String slot) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ONTOLOGY_ENTITY (code, slot) VALUES (?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.executeUpdate();
        }
    }

    private void upsert(String code, String slot) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "MERGE INTO ONTOLOGY_ENTITY (code, slot) KEY (code) VALUES (?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.executeUpdate();
        }
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ONTOLOGY_ENTITY")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private String slotOf(String code) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT slot FROM ONTOLOGY_ENTITY WHERE code = ?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "expected row for code " + code);
                return rs.getString(1);
            }
        }
    }

    private static List<String> splitStatements(String ddl) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : ddl.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                String sql = current.toString().trim();
                statements.add(sql.substring(0, sql.length() - 1));
                current.setLength(0);
            }
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            statements.add(tail);
        }
        return statements;
    }
}
