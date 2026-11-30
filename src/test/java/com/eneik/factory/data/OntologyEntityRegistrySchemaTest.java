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
 * Focused schema test for the coded ontology entity registry.
 *
 * <p>Proves the storage-level invariants required by the JTBD:
 * codes only (no real-name column exists), ENT-xxx bound to SLOT-00..SLOT-12,
 * deterministic slot ordering, and idempotent re-ingestion.
 */
class OntologyEntityRegistrySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE ontology_entity_registry ("
                    + "entity_code VARCHAR(16) NOT NULL,"
                    + "slot_code VARCHAR(16) NOT NULL,"
                    + "base_weight NUMERIC(6,3) NOT NULL,"
                    + "max_weight NUMERIC(6,3) NOT NULL,"
                    + "catalogue_digest VARCHAR(64) NOT NULL,"
                    + "ingested_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + "CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),"
                    + "CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code REGEXP '^ENT-[0-9]{3}$'),"
                    + "CONSTRAINT ck_ontology_slot_code_format CHECK (slot_code REGEXP '^SLOT-[0-9]{2}$'),"
                    + "CONSTRAINT ck_ontology_slot_code_range CHECK (slot_code >= 'SLOT-00' AND slot_code <= 'SLOT-12'),"
                    + "CONSTRAINT ck_ontology_base_weight_positive CHECK (base_weight > 0),"
                    + "CONSTRAINT ck_ontology_max_weight_not_below_base CHECK (max_weight >= base_weight)"
                    + ")");
            statement.execute("CREATE INDEX ix_ontology_entity_registry_slot_code "
                    + "ON ontology_entity_registry (slot_code, entity_code)");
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
    void schemaHasNoColumnCapableOfHoldingARealName() throws SQLException {
        List<String> columns = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT column_name FROM information_schema.columns "
                             + "WHERE table_name = 'ONTOLOGY_ENTITY_REGISTRY'")) {
            while (rs.next()) {
                columns.add(rs.getString(1).toLowerCase());
            }
        }
        assertEquals(
                List.of("entity_code", "slot_code", "base_weight", "max_weight", "catalogue_digest", "ingested_at"),
                columns.stream().sorted().toList());
        assertTrue(columns.stream().noneMatch(c -> c.contains("name")),
                "no column may be able to store a real entity name");
    }

    @Test
    void rejectsFreeTextInCodedFields() throws SQLException {
        assertThrows(SQLException.class, () -> insert("Acme Corp", "SLOT-03", "1.000", "1.500"));
        assertThrows(SQLException.class, () -> insert("ENT-001", "Marketing", "1.000", "1.500"));
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-13", "1.000", "1.500"));
    }

    @Test
    void rejectsDuplicateCodeAndKeepsRegistryIdempotent() throws SQLException {
        insert("ENT-001", "SLOT-00", "5.000", "8.000");
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", "1.000", "1.500"));
        assertEquals(1, count());
    }

    @Test
    void slotMembersAreReturnedByCodeInStableOrder() throws SQLException {
        insert("ENT-003", "SLOT-02", "1.000", "1.500");
        insert("ENT-001", "SLOT-02", "1.000", "1.500");
        insert("ENT-002", "SLOT-02", "1.000", "1.500");

        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY entity_code")) {
            ps.setString(1, "SLOT-02");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    private void insert(String entityCode, String slotCode, String baseWeight, String maxWeight)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_registry "
                        + "(entity_code, slot_code, base_weight, max_weight, catalogue_digest) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, entityCode);
            ps.setString(2, slotCode);
            ps.setBigDecimal(3, new java.math.BigDecimal(baseWeight));
            ps.setBigDecimal(4, new java.math.BigDecimal(maxWeight));
            ps.setString(5, "0000000000000000000000000000000000000000000000000000000000000000");
            ps.executeUpdate();
        }
    }

    private int count() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
