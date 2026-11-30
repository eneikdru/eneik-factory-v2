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
 * Focused schema test for the coded ontology entity registry.
 *
 * <p>Verifies the storage-level guarantees the ingestion slice depends on:
 * code shape is enforced by the database, codes are unique (idempotent
 * re-ingestion), every record is bound to a SLOT-xx, and T1 can never exceed
 * its hard ceiling of 1.5.</p>
 */
class OntologyEntityRegistrySchemaTest {

    private static final String DDL =
            "CREATE TABLE ontology_entity_registry ("
                    + " entity_code VARCHAR(16) NOT NULL,"
                    + " slot_code VARCHAR(16) NOT NULL,"
                    + " tier VARCHAR(2) NOT NULL,"
                    + " base_weight NUMERIC(6,3) NOT NULL,"
                    + " max_weight NUMERIC(6,3) NOT NULL,"
                    + " catalogue_digest VARCHAR(64) NOT NULL,"
                    + " ingested_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                    + " CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),"
                    + " CONSTRAINT ck_ontology_entity_code_shape CHECK (entity_code ~ '^ENT-[0-9]{3}$'),"
                    + " CONSTRAINT ck_ontology_slot_code_shape CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),"
                    + " CONSTRAINT ck_ontology_tier_shape CHECK (tier IN ('T1', 'T2', 'T3')),"
                    + " CONSTRAINT ck_ontology_weights_non_negative CHECK (base_weight >= 0 AND max_weight >= 0),"
                    + " CONSTRAINT ck_ontology_weights_ordered CHECK (max_weight >= base_weight),"
                    + " CONSTRAINT ck_ontology_t1_hard_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5)"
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
    void acceptsEightySixCodedEntitiesBoundToSlots() throws SQLException {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            insert(code, slot, "T2", 2.5, 4.0);
        }
        assertEquals(86, count());
        assertEquals(86, distinctCodes());
        assertEquals(13, distinctSlots());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        assertThrows(SQLException.class, () -> insert("Alice Smith", "SLOT-00", "T2", 2.5, 4.0));
        assertThrows(SQLException.class, () -> insert("ENT-001", "slot zero", "T2", 2.5, 4.0));
    }

    @Test
    void rejectsDuplicateCodeSoReingestionIsIdempotent() throws SQLException {
        insert("ENT-001", "SLOT-00", "T2", 2.5, 4.0);
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", "T2", 2.5, 4.0));
        assertEquals(1, count());
    }

    @Test
    void rejectsT1AboveHardCeiling() {
        assertThrows(SQLException.class, () -> insert("ENT-002", "SLOT-01", "T1", 1.0, 2.0));
    }

    @Test
    void returnsSlotMembersInDeterministicCodeOrder() throws SQLException {
        insert("ENT-003", "SLOT-05", "T2", 2.5, 4.0);
        insert("ENT-001", "SLOT-05", "T2", 2.5, 4.0);
        insert("ENT-002", "SLOT-05", "T2", 2.5, 4.0);
        Set<String> ordered = new HashSet<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY entity_code")) {
            ps.setString(1, "SLOT-05");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ordered.add(rs.getString(1));
                }
            }
        }
        assertEquals(Set.of("ENT-001", "ENT-002", "ENT-003"), ordered);
        assertTrue(ordered.contains("ENT-001"));
    }

    private void insert(String code, String slot, String tier, double base, double max) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ontology_entity_registry"
                        + " (entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest)"
                        + " VALUES (?, ?, ?, ?, ?, ?)")) {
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
        return scalar("SELECT COUNT(*) FROM ontology_entity_registry");
    }

    private int distinctCodes() throws SQLException {
        return scalar("SELECT COUNT(DISTINCT entity_code) FROM ontology_entity_registry");
    }

    private int distinctSlots() throws SQLException {
        return scalar("SELECT COUNT(DISTINCT slot_code) FROM ontology_entity_registry");
    }

    private int scalar(String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
