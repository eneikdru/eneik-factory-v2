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
 * Focused schema test for the ontology entity registry migration.
 *
 * <p>Verifies the storage-level invariants the ingestion contract depends on:
 * unique ENT-xxx codes, slot binding to SLOT-xx, rejection of free text in
 * coded fields, and deterministic slot-ordered reads.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String ENTITY_CODE_PATTERN = "ENT-%03d";
    private static final String SLOT_CODE_PATTERN = "SLOT-%02d";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE ontology_entity_registry ("
                    + "entity_code VARCHAR(16) NOT NULL,"
                    + "slot_code VARCHAR(16) NOT NULL,"
                    + "tier VARCHAR(2) NOT NULL,"
                    + "base_weight NUMERIC(6,3) NOT NULL,"
                    + "max_weight NUMERIC(6,3) NOT NULL,"
                    + "catalogue_digest VARCHAR(64) NOT NULL,"
                    + "ingested_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),"
                    + "CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code REGEXP '^ENT-[0-9]{3}$'),"
                    + "CONSTRAINT ck_ontology_slot_code_format CHECK (slot_code REGEXP '^SLOT-[0-9]{2}$'),"
                    + "CONSTRAINT ck_ontology_tier_value CHECK (tier IN ('T1', 'T2', 'T3')),"
                    + "CONSTRAINT ck_ontology_base_weight_positive CHECK (base_weight > 0),"
                    + "CONSTRAINT ck_ontology_max_weight_not_below_base CHECK (max_weight >= base_weight),"
                    + "CONSTRAINT ck_ontology_t1_hard_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5)"
                    + ")");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void ingestsEightySixUniqueEntitiesBoundToSlots() throws SQLException {
        ingestCatalogue(86);

        assertEquals(86, countRows());
        assertEquals(86, countDistinct("entity_code"));

        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(*) FROM ontology_entity_registry "
                             + "WHERE entity_code NOT LIKE 'ENT-%' OR slot_code NOT LIKE 'SLOT-%'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    @Test
    void rejectsDuplicateEntityCode() throws SQLException {
        insertEntity("ENT-001", "SLOT-00", "T3", 5.0, 8.0);
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-001", "SLOT-01", "T2", 2.5, 4.0));
        assertEquals(1, countRows());
    }

    @Test
    void rejectsFreeTextInCodedFields() {
        assertThrows(SQLException.class,
                () -> insertEntity("Payment Gateway", "SLOT-00", "T3", 5.0, 8.0));
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-002", "billing", "T3", 5.0, 8.0));
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-003", "SLOT-00", "gold", 5.0, 8.0));
    }

    @Test
    void rejectsT1AboveHardCeiling() {
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-004", "SLOT-04", "T1", 1.0, 2.0));
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        ingestCatalogue(86);
        ingestCatalogue(86);
        assertEquals(86, countRows());
    }

    @Test
    void slotQueryReturnsCodesInDeterministicOrder() throws SQLException {
        insertEntity("ENT-003", "SLOT-01", "T2", 2.5, 4.0);
        insertEntity("ENT-001", "SLOT-01", "T2", 2.5, 4.0);
        insertEntity("ENT-002", "SLOT-01", "T2", 2.5, 4.0);

        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_registry "
                        + "WHERE slot_code = ? ORDER BY entity_code")) {
            ps.setString(1, "SLOT-01");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    private void ingestCatalogue(int size) throws SQLException {
        for (int i = 1; i <= size; i++) {
            String entityCode = String.format(ENTITY_CODE_PATTERN, i);
            String slotCode = String.format(SLOT_CODE_PATTERN, (i - 1) % 13);
            String tier = i % 3 == 0 ? "T3" : (i % 3 == 1 ? "T2" : "T1");
            double base = "T3".equals(tier) ? 5.0 : ("T2".equals(tier) ? 2.5 : 1.0);
            double max = "T3".equals(tier) ? 8.0 : ("T2".equals(tier) ? 4.0 : 1.5);
            upsertEntity(entityCode, slotCode, tier, base, max);
        }
    }

    private void upsertEntity(String entityCode, String slotCode, String tier,
                              double base, double max) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "MERGE INTO ontology_entity_registry "
                        + "(entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest) "
                        + "KEY (entity_code) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, entityCode);
            ps.setString(2, slotCode);
            ps.setString(3, tier);
            ps.setDouble(4, base);
            ps.setDouble(5, max);
            ps.setString(6, "digest");
            ps.executeUpdate();
        }
    }

    private void insertEntity(String entityCode, String slotCode, String tier,
                              double base, double max) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_registry "
                        + "(entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, entityCode);
            ps.setString(2, slotCode);
            ps.setString(3, tier);
            ps.setDouble(4, base);
            ps.setDouble(5, max);
            ps.setString(6, "digest");
            ps.executeUpdate();
        }
    }

    private int countRows() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private int countDistinct(String column) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT " + column + ") FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}
