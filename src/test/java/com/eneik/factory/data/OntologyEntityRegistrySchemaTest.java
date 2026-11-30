package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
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
 * <p>Verifies the storage shape required by the coded-entity slice: codes only,
 * one row per entity code, slot binding, and deterministic ordering by code.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String DDL =
            "CREATE TABLE ontology_entity_registry ("
                    + " entity_code VARCHAR(16) NOT NULL,"
                    + " slot_code VARCHAR(16) NOT NULL,"
                    + " tier VARCHAR(8) NOT NULL,"
                    + " base_weight NUMERIC(6,3) NOT NULL,"
                    + " max_weight NUMERIC(6,3) NOT NULL,"
                    + " ingested_at TIMESTAMPTZ NOT NULL DEFAULT now(),"
                    + " CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),"
                    + " CONSTRAINT ck_ontology_entity_registry_entity_code"
                    + " CHECK (entity_code ~ '^ENT-[0-9]{3}$'),"
                    + " CONSTRAINT ck_ontology_entity_registry_slot_code"
                    + " CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),"
                    + " CONSTRAINT ck_ontology_entity_registry_tier"
                    + " CHECK (tier IN ('T1', 'T2', 'T3')),"
                    + " CONSTRAINT ck_ontology_entity_registry_weights"
                    + " CHECK (base_weight > 0 AND max_weight >= base_weight)"
                    + ")";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:hsqldb:mem:ontology_registry_schema", "SA", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET DATABASE SQL SYNTAX PGS TRUE");
            statement.execute(DDL);
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE ontology_entity_registry");
        }
        connection.close();
    }

    @Test
    void acceptsCodedEntityBoundToSlot() throws SQLException {
        insert("ENT-001", "SLOT-00", "T3", "5.000", "8.000");
        assertEquals(1, count());
    }

    @Test
    void rejectsDuplicateEntityCode() throws SQLException {
        insert("ENT-001", "SLOT-00", "T3", "5.000", "8.000");
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", "T2", "2.500", "4.000"));
        assertEquals(1, count());
    }

    @Test
    void rejectsFreeTextInCodedField() throws SQLException {
        assertThrows(SQLException.class, () -> insert("Alice", "SLOT-00", "T3", "5.000", "8.000"));
        assertThrows(SQLException.class, () -> insert("ENT-002", "Slot Zero", "T3", "5.000", "8.000"));
        assertEquals(0, count());
    }

    @Test
    void rejectsUnknownTierAndInvertedWeights() throws SQLException {
        assertThrows(SQLException.class, () -> insert("ENT-003", "SLOT-02", "T9", "1.000", "1.500"));
        assertThrows(SQLException.class, () -> insert("ENT-004", "SLOT-02", "T1", "2.000", "1.500"));
        assertEquals(0, count());
    }

    @Test
    void returnsSlotMembersInStableCodeOrder() throws SQLException {
        insert("ENT-003", "SLOT-05", "T1", "1.000", "1.500");
        insert("ENT-001", "SLOT-05", "T1", "1.000", "1.500");
        insert("ENT-002", "SLOT-05", "T1", "1.000", "1.500");
        insert("ENT-004", "SLOT-06", "T2", "2.500", "4.000");

        List<String> codes = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT entity_code FROM ontology_entity_registry"
                                + " WHERE slot_code = 'SLOT-05' ORDER BY entity_code")) {
            while (rs.next()) {
                codes.add(rs.getString(1));
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    @Test
    void reingestionIsIdempotentAtStorageBoundary() throws SQLException {
        insert("ENT-001", "SLOT-00", "T3", "5.000", "8.000");
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "MERGE INTO ontology_entity_registry"
                            + " (entity_code, slot_code, tier, base_weight, max_weight)"
                            + " KEY (entity_code)"
                            + " VALUES ('ENT-001', 'SLOT-00', 'T3', 5.000, 8.000)");
        }
        assertEquals(1, count());
    }

    private void insert(String entityCode, String slotCode, String tier, String base, String max)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "INSERT INTO ontology_entity_registry"
                            + " (entity_code, slot_code, tier, base_weight, max_weight)"
                            + " VALUES ('" + entityCode + "', '" + slotCode + "', '" + tier + "', "
                            + base + ", " + max + ")");
        }
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }
}
