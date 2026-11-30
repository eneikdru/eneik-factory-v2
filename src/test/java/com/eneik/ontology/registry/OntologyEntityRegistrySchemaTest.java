package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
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
 * Focused schema test for the ontology entity registry.
 *
 * <p>Verifies the storage-layer invariants required by the coded-entity ingestion slice:
 * codes are the only identity, every record is bound to exactly one slot, free text cannot
 * be stored, and re-ingestion is idempotent.</p>
 */
class OntologyEntityRegistrySchemaTest {

    private static final String DDL =
            "CREATE TABLE ontology_entity_registry ("
                    + " code VARCHAR(16) NOT NULL,"
                    + " slot_code VARCHAR(16) NOT NULL,"
                    + " tier VARCHAR(8) NOT NULL,"
                    + " base_weight NUMERIC(6,3) NOT NULL,"
                    + " max_weight NUMERIC(6,3) NOT NULL,"
                    + " effective_weight NUMERIC(6,3) NOT NULL,"
                    + " CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (code),"
                    + " CONSTRAINT ck_ontology_entity_code_format CHECK (code ~ '^ENT-[0-9]{3}$'),"
                    + " CONSTRAINT ck_ontology_entity_slot_format CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),"
                    + " CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1', 'T2', 'T3')),"
                    + " CONSTRAINT ck_ontology_entity_weights_non_negative"
                    + " CHECK (base_weight >= 0 AND max_weight >= 0 AND effective_weight >= 0),"
                    + " CONSTRAINT ck_ontology_entity_effective_within_max"
                    + " CHECK (effective_weight <= max_weight),"
                    + " CONSTRAINT ck_ontology_entity_t1_hard_ceiling"
                    + " CHECK (tier <> 'T1' OR effective_weight <= 1.5)"
                    + ")";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute(DDL);
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS ontology_entity_registry");
        }
        connection.close();
    }

    @Test
    void acceptsEightySixUniqueCodesBoundToSlots() throws SQLException {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            insert(code, slot, "T2", "2.500", "4.000", "2.500");
        }
        assertEquals(86, count());
        assertEquals(86, countDistinctCodes());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        assertThrows(SQLException.class,
                () -> insert("ENT-001", "SLOT-00", "T2", "2.500", "4.000", "2.500"));
        assertThrows(SQLException.class,
                () -> insert("ENT-001", "the real name", "T2", "2.500", "4.000", "2.500"));
        assertThrows(SQLException.class,
                () -> insert("real name", "SLOT-00", "T2", "2.500", "4.000", "2.500"));
    }

    @Test
    void rejectsDuplicateCode() throws SQLException {
        insert("ENT-001", "SLOT-00", "T2", "2.500", "4.000", "2.500");
        assertThrows(SQLException.class,
                () -> insert("ENT-001", "SLOT-01", "T2", "2.500", "4.000", "2.500"));
        assertEquals(1, count());
    }

    @Test
    void rejectsT1AboveHardCeiling() {
        assertThrows(SQLException.class,
                () -> insert("ENT-001", "SLOT-00", "T1", "1.000", "1.500", "1.600"));
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        insert("ENT-001", "SLOT-00", "T2", "2.500", "4.000", "2.500");
        upsert("ENT-001", "SLOT-00", "T2", "2.500", "4.000", "2.500");
        upsert("ENT-001", "SLOT-00", "T2", "2.500", "4.000", "2.500");
        assertEquals(1, count());
    }

    @Test
    void slotQueryReturnsCodesInStableOrder() throws SQLException {
        insert("ENT-003", "SLOT-01", "T2", "2.500", "4.000", "2.500");
        insert("ENT-001", "SLOT-01", "T2", "2.500", "4.000", "2.500");
        insert("ENT-002", "SLOT-01", "T2", "2.500", "4.000", "2.500");
        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY code")) {
            ps.setString(1, "SLOT-01");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    private void insert(String code, String slot, String tier,
                        String base, String max, String effective) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_registry"
                        + " (code, slot_code, tier, base_weight, max_weight, effective_weight)"
                        + " VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.setString(3, tier);
            ps.setBigDecimal(4, new BigDecimal(base));
            ps.setBigDecimal(5, new BigDecimal(max));
            ps.setBigDecimal(6, new BigDecimal(effective));
            ps.executeUpdate();
        }
    }

    private void upsert(String code, String slot, String tier,
                        String base, String max, String effective) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "MERGE INTO ontology_entity_registry"
                        + " (code, slot_code, tier, base_weight, max_weight, effective_weight)"
                        + " KEY (code) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.setString(3, tier);
            ps.setBigDecimal(4, new BigDecimal(base));
            ps.setBigDecimal(5, new BigDecimal(max));
            ps.setBigDecimal(6, new BigDecimal(effective));
            ps.executeUpdate();
        }
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private int countDistinctCodes() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT COUNT(DISTINCT code) FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}