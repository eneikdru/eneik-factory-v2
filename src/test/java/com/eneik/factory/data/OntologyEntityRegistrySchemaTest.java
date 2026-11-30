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
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the ontology entity registry migration.
 *
 * <p>Verifies the coded-only storage contract: unique ENT-xxx codes, slot binding
 * restricted to SLOT-00..SLOT-12, T1 hard ceiling of 1.5, and idempotent re-ingestion
 * via the natural primary key.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology;DB_CLOSE_DELAY=-1", "sa", "");
        connection.createStatement().execute("RUNSCRIPT FROM '" + MIGRATION + "'");
    }

    @AfterEach
    void tearDown() throws Exception {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP TABLE IF EXISTS ontology_entity_registry");
        }
        connection.close();
    }

    @Test
    void acceptsEightySixUniqueCodesBoundToSlots() throws Exception {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            insert(code, slot, "T2", 2.5, 4.0);
        }
        assertEquals(86, count());
        assertEquals(86, distinctCodes());
    }

    @Test
    void rejectsDuplicateCode() throws Exception {
        insert("ENT-001", "SLOT-00", "T1", 1.0, 1.5);
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", "T1", 1.0, 1.5));
        assertEquals(1, count());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        assertThrows(SQLException.class, () -> insert("Alpha Entity", "SLOT-00", "T1", 1.0, 1.5));
        assertThrows(SQLException.class, () -> insert("ENT-001", "slot zero", "T1", 1.0, 1.5));
    }

    @Test
    void rejectsSlotOutsideDomain() {
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-13", "T1", 1.0, 1.5));
    }

    @Test
    void rejectsT1AboveHardCeiling() {
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-00", "T1", 1.0, 2.0));
    }

    @Test
    void reingestionIsIdempotent() throws Exception {
        insert("ENT-001", "SLOT-00", "T3", 5.0, 8.0);
        insert("ENT-001", "SLOT-00", "T3", 5.0, 8.0);
        assertEquals(1, count());
    }

    @Test
    void slotQueryReturnsCodesInStableOrder() throws Exception {
        insert("ENT-003", "SLOT-02", "T2", 2.5, 4.0);
        insert("ENT-001", "SLOT-02", "T2", 2.5, 4.0);
        insert("ENT-002", "SLOT-02", "T2", 2.5, 4.0);
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY entity_code")) {
            ps.setString(1, "SLOT-02");
            try (ResultSet rs = ps.executeQuery()) {
                StringBuilder sb = new StringBuilder();
                while (rs.next()) {
                    sb.append(rs.getString(1)).append(',');
                }
                assertEquals("ENT-001,ENT-002,ENT-003,", sb.toString());
            }
        }
    }

    private void insert(String code, String slot, String tier, double base, double max) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_registry "
                        + "(entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.setString(3, tier);
            ps.setBigDecimal(4, java.math.BigDecimal.valueOf(base));
            ps.setBigDecimal(5, java.math.BigDecimal.valueOf(max));
            ps.setString(6, "digest");
            ps.executeUpdate();
        }
    }

    private int count() throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private int distinctCodes() throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(DISTINCT entity_code) FROM ontology_entity_registry")) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
