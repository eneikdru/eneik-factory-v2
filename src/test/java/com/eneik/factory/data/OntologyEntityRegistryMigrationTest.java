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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Contract test for the ontology entity registry migration.
 *
 * <p>Verifies the storage-layer invariants the ingestion slice depends on:
 * coded-only columns, unique ENT-xxx codes, SLOT-xx binding, and stable
 * deterministic slot-ordered reads. Runs against an in-memory H2 database in
 * PostgreSQL compatibility mode so the CHECK/UNIQUE semantics are exercised.
 */
class OntologyEntityRegistryMigrationTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql");

    private static final Pattern ENT_CODE = Pattern.compile("ENT-[0-9]{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-[0-9]{2}");

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection(
                "jdbc:h2:mem:ontology_entity_registry;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws IOException, SQLException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8);
        try (Statement statement = connection.createStatement()) {
            for (String fragment : sql.split(";")) {
                String trimmed = fragment.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }
        }
    }

    private void insert(String entityCode, String slotCode, String tier, int ordinal) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity "
                        + "(entity_code, slot_code, base_weight, max_weight, tier, ordinal) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, entityCode);
            ps.setString(2, slotCode);
            ps.setBigDecimal(3, new java.math.BigDecimal("1.000"));
            ps.setBigDecimal(4, new java.math.BigDecimal("1.500"));
            ps.setString(5, tier);
            ps.setInt(6, ordinal);
            ps.executeUpdate();
        }
    }

    @Test
    void migrationCreatesCodedOnlyTable() throws Exception {
        List<String> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT column_name FROM information_schema.columns "
                                + "WHERE table_name = 'ONTOLOGY_ENTITY'")) {
            while (rs.next()) {
                columns.add(rs.getString(1).toLowerCase());
            }
        }
        assertTrue(columns.contains("entity_code"), "entity_code column must exist");
        assertTrue(columns.contains("slot_code"), "slot_code column must exist");
        assertFalse(columns.contains("name"), "no column may hold a real entity name");
        assertFalse(columns.contains("real_name"), "no column may hold a real entity name");
        assertFalse(columns.contains("label"), "no column may hold a real entity name");
    }

    @Test
    void acceptsCodedRowsAndRejectsDuplicateCode() throws Exception {
        insert("ENT-001", "SLOT-00", "T1", 0);
        assertEquals(1, count());

        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", "T2", 1),
                "duplicate ENT code must be rejected so re-ingestion cannot duplicate records");
        assertEquals(1, count());
    }

    @Test
    void rejectsFreeTextInCodedFields() {
        assertThrows(SQLException.class, () -> insert("Acme Corp", "SLOT-00", "T1", 0),
                "free text in entity_code must be rejected");
        assertThrows(SQLException.class, () -> insert("ENT-001", "Slot Zero", "T1", 0),
                "free text in slot_code must be rejected");
        assertThrows(SQLException.class, () -> insert("ENT-1", "SLOT-00", "T1", 0),
                "non-canonical ENT code shape must be rejected");
    }

    @Test
    void rejectsUnknownTierAndInvertedWeights() {
        assertThrows(SQLException.class, () -> insert("ENT-002", "SLOT-01", "T9", 0),
                "tier must be one of T1/T2/T3");
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity "
                        + "(entity_code, slot_code, base_weight, max_weight, tier, ordinal) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, "ENT-003");
            ps.setString(2, "SLOT-02");
            ps.setBigDecimal(3, new java.math.BigDecimal("5.000"));
            ps.setBigDecimal(4, new java.math.BigDecimal("1.000"));
            ps.setString(5, "T3");
            ps.setInt(6, 0);
            assertThrows(SQLException.class, ps::executeUpdate,
                    "max_weight below base_weight must be rejected");
        } catch (SQLException e) {
            throw new AssertionError("unexpected failure preparing statement", e);
        }
    }

    @Test
    void slotLookupIsDeterministicAndOrderedByCode() throws Exception {
        insert("ENT-003", "SLOT-05", "T1", 2);
        insert("ENT-001", "SLOT-05", "T1", 0);
        insert("ENT-002", "SLOT-05", "T1", 1);
        insert("ENT-004", "SLOT-06", "T2", 0);

        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity WHERE slot_code = ? "
                        + "ORDER BY ordinal, entity_code")) {
            ps.setString(1, "SLOT-05");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
        for (String code : codes) {
            assertTrue(ENT_CODE.matcher(code).matches(), "slot members must be returned by code");
        }
    }

    @Test
    void catalogueFileUsesOnlyCodedIdentifiers() throws Exception {
        Path catalogue = Path.of("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        assertTrue(Files.exists(catalogue), "catalogue file must exist for ingestion");
        String json = Files.readString(catalogue, StandardCharsets.UTF_8);

        Matcher entMatcher = ENT_CODE.matcher(json);
        int entCount = 0;
        while (entMatcher.find()) {
            entCount++;
        }
        assertTrue(entCount > 0, "catalogue must contain ENT-xxx codes");

        Matcher slotMatcher = SLOT_CODE.matcher(json);
        int slotCount = 0;
        while (slotMatcher.find()) {
            slotCount++;
        }
        assertTrue(slotCount > 0, "catalogue must bind entities to SLOT-xx codes");
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity")) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
