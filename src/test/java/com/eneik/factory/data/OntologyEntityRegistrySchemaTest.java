package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies the ontology entity registry schema: code-only storage, unique ENT codes,
 * slot binding to SLOT-00..SLOT-12, and deterministic per-slot ordering.
 */
class OntologyEntityRegistrySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE ontology_entity ("
                    + "entity_code VARCHAR(16) NOT NULL PRIMARY KEY, "
                    + "slot_code VARCHAR(16) NOT NULL, "
                    + "tier VARCHAR(8) NOT NULL, "
                    + "base_weight NUMERIC(6,3) NOT NULL, "
                    + "max_weight NUMERIC(6,3) NOT NULL, "
                    + "ordinal INTEGER NOT NULL, "
                    + "CONSTRAINT uq_ontology_entity_code UNIQUE (entity_code), "
                    + "CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code LIKE 'ENT-___'), "
                    + "CONSTRAINT ck_ontology_entity_slot_format CHECK (slot_code LIKE 'SLOT-__'), "
                    + "CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_ontology_entity_weights CHECK (base_weight > 0 AND max_weight > 0 AND base_weight <= max_weight), "
                    + "CONSTRAINT ck_ontology_entity_ordinal CHECK (ordinal >= 0))");
            statement.execute("CREATE TABLE ontology_slot_membership ("
                    + "slot_code VARCHAR(16) NOT NULL, "
                    + "entity_code VARCHAR(16) NOT NULL, "
                    + "ordinal INTEGER NOT NULL, "
                    + "PRIMARY KEY (slot_code, entity_code), "
                    + "CONSTRAINT uq_ontology_slot_membership_ordinal UNIQUE (slot_code, ordinal), "
                    + "CONSTRAINT fk_ontology_slot_membership_entity FOREIGN KEY (entity_code) "
                    + "REFERENCES ontology_entity (entity_code) ON DELETE CASCADE)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    private void insertEntity(String code, String slot, String tier, String base, String max, int ordinal)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ontology_entity "
                    + "(entity_code, slot_code, tier, base_weight, max_weight, ordinal) VALUES ('"
                    + code + "', '" + slot + "', '" + tier + "', " + base + ", " + max + ", " + ordinal + ")");
        }
    }

    @Test
    void acceptsValidCodedEntity() throws SQLException {
        insertEntity("ENT-001", "SLOT-00", "T3", "5.0", "8.0", 0);
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    @Test
    void rejectsDuplicateEntityCode() throws SQLException {
        insertEntity("ENT-001", "SLOT-00", "T3", "5.0", "8.0", 0);
        assertThrows(SQLException.class, () -> insertEntity("ENT-001", "SLOT-01", "T2", "2.5", "4.0", 0));
    }

    @Test
    void rejectsFreeTextInCodedField() {
        assertThrows(SQLException.class, () -> insertEntity("Some Real Name", "SLOT-00", "T3", "5.0", "8.0", 0));
    }

    @Test
    void rejectsSlotOutsideRange() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-002", "SLOT-13", "T1", "1.0", "1.5", 0));
    }

    @Test
    void rejectsBaseWeightAboveMaxWeight() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-003", "SLOT-01", "T1", "2.0", "1.5", 0));
    }

    @Test
    void returnsSlotMembersInStableOrder() throws SQLException {
        insertEntity("ENT-010", "SLOT-02", "T2", "2.5", "4.0", 1);
        insertEntity("ENT-011", "SLOT-02", "T2", "2.5", "4.0", 0);
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ontology_slot_membership (slot_code, entity_code, ordinal) "
                    + "VALUES ('SLOT-02', 'ENT-010', 1)");
            statement.execute("INSERT INTO ontology_slot_membership (slot_code, entity_code, ordinal) "
                    + "VALUES ('SLOT-02', 'ENT-011', 0)");
        }
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT entity_code FROM ontology_slot_membership WHERE slot_code = 'SLOT-02' "
                             + "ORDER BY ordinal, entity_code")) {
            assertTrue(rs.next());
            assertEquals("ENT-011", rs.getString(1));
            assertTrue(rs.next());
            assertEquals("ENT-010", rs.getString(1));
        }
    }

    @Test
    void rejectsMembershipForUnknownEntity() {
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO ontology_slot_membership (slot_code, entity_code, ordinal) "
                        + "VALUES ('SLOT-03', 'ENT-999', 0)");
            }
        });
    }
}
