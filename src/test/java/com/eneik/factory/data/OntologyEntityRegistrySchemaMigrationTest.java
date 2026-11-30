package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * Verifies the ontology entity registry schema: coded-only storage, unique codes,
 * slot binding, deterministic slot-scoped ordering, and idempotent re-ingestion.
 */
class OntologyEntityRegistrySchemaMigrationTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE DOMAIN IF NOT EXISTS TIMESTAMPTZ AS TIMESTAMP WITH TIME ZONE");
        }
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws Exception {
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of(MIGRATION));
        try (Statement statement = connection.createStatement()) {
            for (String raw : sql.split(";")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("--")) {
                    continue;
                }
                statement.execute(trimmed);
            }
        }
    }

    private void insert(String code, String slot, double base, double max, String hash) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_registry (code, slot_code, base_weight, max_weight, catalogue_hash) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.setBigDecimal(3, java.math.BigDecimal.valueOf(base));
            ps.setBigDecimal(4, java.math.BigDecimal.valueOf(max));
            ps.setString(5, hash);
            ps.executeUpdate();
        }
    }

    @Test
    void acceptsEightySixUniqueCodesBoundToSlots() throws Exception {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            insert(code, slot, 1.0, 1.5, "hash-86");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            assertEquals(86, rs.getInt(1));
        }
    }

    @Test
    void rejectsDuplicateCode() throws Exception {
        insert("ENT-001", "SLOT-00", 1.0, 1.5, "h");
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", 1.0, 1.5, "h"));
    }

    @Test
    void rejectsFreeTextInCodedField() throws Exception {
        assertThrows(SQLException.class, () -> insert("Alice", "SLOT-00", 1.0, 1.5, "h"));
        assertThrows(SQLException.class, () -> insert("ENT-001", "slot zero", 1.0, 1.5, "h"));
    }

    @Test
    void returnsSlotMembersInDeterministicCodeOrder() throws Exception {
        insert("ENT-003", "SLOT-02", 1.0, 1.5, "h");
        insert("ENT-001", "SLOT-02", 1.0, 1.5, "h");
        insert("ENT-002", "SLOT-02", 1.0, 1.5, "h");
        insert("ENT-004", "SLOT-03", 1.0, 1.5, "h");
        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY code")) {
            ps.setString(1, "SLOT-02");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    @Test
    void repeatedIngestionOfSameCatalogueIsIdempotent() throws Exception {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_ingestion (catalogue_hash, entity_count) VALUES (?, ?)")) {
            ps.setString(1, "hash-86");
            ps.setInt(2, 86);
            ps.executeUpdate();
        }
        assertThrows(SQLException.class, () -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO ontology_entity_ingestion (catalogue_hash, entity_count) VALUES (?, ?)")) {
                ps.setString(1, "hash-86");
                ps.setInt(2, 86);
                ps.executeUpdate();
            }
        });
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_ingestion")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }
}
