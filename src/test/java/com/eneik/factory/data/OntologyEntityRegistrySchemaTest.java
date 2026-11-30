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
 * Verifies the ontology coded entity registry schema enforces the acceptance
 * criteria: unique ENT-xxx codes, exactly one SLOT-xx binding per record,
 * deterministic slot ordering, and rejection of free text in coded fields.
 */
class OntologyEntityRegistrySchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE ontology_slot ("
                    + "slot_code VARCHAR(16) NOT NULL PRIMARY KEY, "
                    + "ordinal INTEGER NOT NULL UNIQUE, "
                    + "CONSTRAINT ck_ontology_slot_code CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'))");
            statement.execute("CREATE TABLE ontology_entity ("
                    + "entity_code VARCHAR(16) NOT NULL PRIMARY KEY, "
                    + "slot_code VARCHAR(16) NOT NULL, "
                    + "tier VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(6,3) NOT NULL, "
                    + "max_weight NUMERIC(6,3) NOT NULL, "
                    + "source_file VARCHAR(255) NOT NULL, "
                    + "source_ordinal INTEGER NOT NULL, "
                    + "CONSTRAINT ck_ontology_entity_code CHECK (entity_code ~ '^ENT-[0-9]{3}$'), "
                    + "CONSTRAINT ck_ontology_entity_tier CHECK (tier IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_ontology_entity_weights CHECK (base_weight > 0 AND max_weight >= base_weight), "
                    + "CONSTRAINT ck_ontology_entity_t1_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5), "
                    + "CONSTRAINT ck_ontology_entity_source_ordinal CHECK (source_ordinal >= 0), "
                    + "CONSTRAINT fk_ontology_entity_slot FOREIGN KEY (slot_code) REFERENCES ontology_slot (slot_code), "
                    + "CONSTRAINT uq_ontology_entity_source UNIQUE (source_file, source_ordinal))");
            for (int i = 0; i <= 12; i++) {
                statement.execute(String.format(
                        "INSERT INTO ontology_slot (slot_code, ordinal) VALUES ('SLOT-%02d', %d)", i, i));
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        connection.close();
    }

    @Test
    void acceptsEightySixUniqueCodedEntitiesBoundToSlots() throws SQLException {
        for (int i = 1; i <= 86; i++) {
            insertEntity(String.format("ENT-%03d", i), String.format("SLOT-%02d", i % 13), "T2", 2.5, 4.0, i);
        }
        assertEquals(86, countEntities());
        assertEquals(86, countDistinctCodes());
    }

    @Test
    void rejectsDuplicateEntityCode() throws SQLException {
        insertEntity("ENT-001", "SLOT-00", "T2", 2.5, 4.0, 0);
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-001", "SLOT-01", "T2", 2.5, 4.0, 1));
    }

    @Test
    void rejectsFreeTextInCodedField() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertEntity("Real Name Here", "SLOT-00", "T2", 2.5, 4.0, 0));
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-002", "not-a-slot", "T2", 2.5, 4.0, 1));
    }

    @Test
    void rejectsT1AboveHardCeiling() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-003", "SLOT-00", "T1", 1.0, 2.0, 0));
    }

    @Test
    void rejectsEntityBoundToUnknownSlot() throws SQLException {
        assertThrows(SQLException.class,
                () -> insertEntity("ENT-004", "SLOT-99", "T2", 2.5, 4.0, 0));
    }

    @Test
    void slotMembershipIsReturnedInStableCodeOrder() throws SQLException {
        insertEntity("ENT-010", "SLOT-03", "T2", 2.5, 4.0, 0);
        insertEntity("ENT-002", "SLOT-03", "T2", 2.5, 4.0, 1);
        insertEntity("ENT-007", "SLOT-03", "T2", 2.5, 4.0, 2);
        List<String> codes = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT entity_code FROM ontology_entity WHERE slot_code = 'SLOT-03' ORDER BY entity_code")) {
            while (rs.next()) {
                codes.add(rs.getString(1));
            }
        }
        assertEquals(List.of("ENT-002", "ENT-007", "ENT-010"), codes);
    }

    @Test
    void secondIngestionRunIsIdempotent() throws SQLException {
        insertEntity("ENT-001", "SLOT-00", "T2", 2.5, 4.0, 0);
        insertEntity("ENT-002", "SLOT-01", "T2", 2.5, 4.0, 1);
        long before = countEntities();
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO ontology_entity (entity_code, slot_code, tier, base_weight, max_weight, source_file, source_ordinal) "
                    + "VALUES ('ENT-001','SLOT-00','T2',2.5,4.0,'ONTOLOGY_ENTITIES.json',0) "
                    + "ON CONFLICT (entity_code) DO NOTHING");
            statement.execute("INSERT INTO ontology_entity (entity_code, slot_code, tier, base_weight, max_weight, source_file, source_ordinal) "
                    + "VALUES ('ENT-002','SLOT-01','T2',2.5,4.0,'ONTOLOGY_ENTITIES.json',1) "
                    + "ON CONFLICT (entity_code) DO NOTHING");
        }
        assertEquals(before, countEntities());
        assertTrue(before == 2L);
    }

    private void insertEntity(String code, String slot, String tier, double base, double max, int ordinal)
            throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(String.format(
                    "INSERT INTO ontology_entity (entity_code, slot_code, tier, base_weight, max_weight, source_file, source_ordinal) "
                            + "VALUES ('%s','%s','%s',%s,%s,'ONTOLOGY_ENTITIES.json',%d)",
                    code, slot, tier, base, max, ordinal));
        }
    }

    private long countEntities() throws SQLException {
        return scalar("SELECT COUNT(*) FROM ontology_entity");
    }

    private long countDistinctCodes() throws SQLException {
        return scalar("SELECT COUNT(DISTINCT entity_code) FROM ontology_entity");
    }

    private long scalar(String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
