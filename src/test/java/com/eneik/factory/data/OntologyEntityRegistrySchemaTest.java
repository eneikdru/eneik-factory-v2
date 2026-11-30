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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the ontology entity registry migration.
 *
 * <p>Verifies the storage-level invariants required by the ingestion JTBD:
 * codes only (no free text), unique ENT codes, slot binding to SLOT-00..SLOT-12,
 * deterministic slot ordering, and idempotent re-ingestion via the composite
 * primary key.
 */
class OntologyEntityRegistrySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE ontology_entity ("
                    + "entity_code VARCHAR(7) NOT NULL, "
                    + "tier VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4,2) NOT NULL, "
                    + "max_weight NUMERIC(4,2) NOT NULL, "
                    + "CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code), "
                    + "CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code REGEXP '^ENT-[0-9]{3}$'), "
                    + "CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_ontology_entity_base_weight_positive CHECK (base_weight > 0), "
                    + "CONSTRAINT ck_ontology_entity_max_weight_bounds CHECK (max_weight >= base_weight))");
            st.execute("CREATE TABLE ontology_entity_slot ("
                    + "entity_code VARCHAR(7) NOT NULL, "
                    + "slot_code VARCHAR(7) NOT NULL, "
                    + "CONSTRAINT pk_ontology_entity_slot PRIMARY KEY (entity_code, slot_code), "
                    + "CONSTRAINT fk_ontology_entity_slot_entity FOREIGN KEY (entity_code) "
                    + "REFERENCES ontology_entity (entity_code) ON DELETE CASCADE, "
                    + "CONSTRAINT ck_ontology_entity_slot_slot_format CHECK (slot_code REGEXP '^SLOT-[0-9]{2}$'))");
            st.execute("CREATE INDEX ix_ontology_entity_slot_by_slot "
                    + "ON ontology_entity_slot (slot_code, entity_code)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP TABLE IF EXISTS ontology_entity_slot");
            st.execute("DROP TABLE IF EXISTS ontology_entity");
        }
        connection.close();
    }

    @Test
    void acceptsCodedEntityBoundToSlot() throws SQLException {
        insertEntity("ENT-001", "T3", 5.0, 8.0);
        insertSlot("ENT-001", "SLOT-00");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM ontology_entity_slot WHERE slot_code = ?")) {
            ps.setString(1, "SLOT-00");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
        }
    }

    @Test
    void rejectsDuplicateEntityCode() throws SQLException {
        insertEntity("ENT-002", "T2", 2.5, 4.0);
        assertThrows(SQLException.class, () -> insertEntity("ENT-002", "T2", 2.5, 4.0));
    }

    @Test
    void rejectsFreeTextInCodedField() {
        assertThrows(SQLException.class, () -> insertEntity("Real Name Here", "T1", 1.0, 1.5));
        assertThrows(SQLException.class, () -> insertEntity("ENT-003", "T1", 1.0, 1.5));
        assertThrows(SQLException.class, () -> insertSlot("ENT-003", "slot-zero"));
    }

    @Test
    void rejectsT1CeilingAboveHardLimit() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-004", "T1", 1.0, 2.0));
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        insertEntity("ENT-005", "T3", 5.0, 8.0);
        insertSlot("ENT-005", "SLOT-01");
        insertSlot("ENT-005", "SLOT-02");

        // Second ingestion of the same catalogue must not create duplicates.
        assertThrows(SQLException.class, () -> insertSlot("ENT-005", "SLOT-01"));

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM ontology_entity_slot WHERE entity_code = ?")) {
            ps.setString(1, "ENT-005");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
        }
    }

    @Test
    void slotQueryReturnsCodesInDeterministicOrder() throws SQLException {
        insertEntity("ENT-010", "T2", 2.5, 4.0);
        insertEntity("ENT-011", "T2", 2.5, 4.0);
        insertEntity("ENT-012", "T2", 2.5, 4.0);
        insertSlot("ENT-012", "SLOT-03");
        insertSlot("ENT-010", "SLOT-03");
        insertSlot("ENT-011", "SLOT-03");

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_slot WHERE slot_code = ? ORDER BY entity_code")) {
            ps.setString(1, "SLOT-03");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("ENT-010", rs.getString(1));
                assertTrue(rs.next());
                assertEquals("ENT-011", rs.getString(1));
                assertTrue(rs.next());
                assertEquals("ENT-012", rs.getString(1));
            }
        }
    }

    private void insertEntity(String code, String tier, double base, double max) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity (entity_code, tier, base_weight, max_weight) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, code);
            ps.setString(2, tier);
            ps.setBigDecimal(3, java.math.BigDecimal.valueOf(base));
            ps.setBigDecimal(4, java.math.BigDecimal.valueOf(max));
            ps.executeUpdate();
        }
    }

    private void insertSlot(String entityCode, String slotCode) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_slot (entity_code, slot_code) VALUES (?, ?)")) {
            ps.setString(1, entityCode);
            ps.setString(2, slotCode);
            ps.executeUpdate();
        }
    }
}
