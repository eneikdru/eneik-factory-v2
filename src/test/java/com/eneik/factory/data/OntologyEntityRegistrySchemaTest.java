package com.eneik.factory.data;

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
 * Focused storage-layer verification for the coded ontology entity registry.
 *
 * <p>Runs against an in-memory H2 database in PostgreSQL compatibility mode and
 * asserts the invariants that must hold at the storage boundary, independent of
 * any application service: codes only, unique ENT codes, slot binding, tier
 * ceilings (T1 never exceeds 1.5), and idempotent re-ingestion.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String INSERT_SQL =
            "INSERT INTO ontology_entity_registry "
                    + "(entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest) "
                    + "VALUES (?, ?, ?, ?, ?, ?) "
                    + "ON CONFLICT (entity_code) DO NOTHING";

    private static final String DIGEST =
            "0000000000000000000000000000000000000000000000000000000000000000";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE ontology_entity_registry ("
                            + "entity_code VARCHAR(16) NOT NULL,"
                            + "slot_code VARCHAR(16) NOT NULL,"
                            + "tier VARCHAR(2) NOT NULL,"
                            + "base_weight NUMERIC(4,2) NOT NULL,"
                            + "max_weight NUMERIC(4,2) NOT NULL,"
                            + "catalogue_digest VARCHAR(64) NOT NULL,"
                            + "ingested_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),"
                            + "CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),"
                            + "CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code ~ '^ENT-[0-9]{3}$'),"
                            + "CONSTRAINT ck_ontology_slot_code_format CHECK (slot_code ~ '^SLOT-[0-9]{2}$'),"
                            + "CONSTRAINT ck_ontology_tier_domain CHECK (tier IN ('T1','T2','T3')),"
                            + "CONSTRAINT ck_ontology_tier_weight_ceiling CHECK ("
                            + "(tier = 'T1' AND base_weight >= 0 AND max_weight <= 1.5 AND base_weight <= max_weight)"
                            + " OR (tier = 'T2' AND base_weight >= 0 AND max_weight <= 4.0 AND base_weight <= max_weight)"
                            + " OR (tier = 'T3' AND base_weight >= 0 AND max_weight <= 8.0 AND base_weight <= max_weight)),"
                            + "CONSTRAINT ck_ontology_catalogue_digest_format CHECK (catalogue_digest ~ '^[0-9a-f]{64}$')"
                            + ")");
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
    void ingestsEightySixUniqueCodesBoundToSlots() throws SQLException {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            insert(code, slot, "T1", "1.00", "1.50");
        }

        assertEquals(86, countAll());
        assertEquals(86, countDistinct("entity_code"));
        assertEquals(13, countDistinct("slot_code"));
    }

    @Test
    void rejectsDuplicateCode() throws SQLException {
        insert("ENT-001", "SLOT-00", "T1", "1.00", "1.50");
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-01", "T1", "1.00", "1.50"));
    }

    @Test
    void rejectsFreeTextInCodedFields() {
        assertThrows(SQLException.class, () -> insert("Alice", "SLOT-00", "T1", "1.00", "1.50"));
        assertThrows(SQLException.class, () -> insert("ENT-001", "Slot Zero", "T1", "1.00", "1.50"));
    }

    @Test
    void t1NeverExceedsHardCeiling() {
        assertThrows(SQLException.class, () -> insert("ENT-001", "SLOT-00", "T1", "1.00", "1.51"));
        assertThrows(SQLException.class, () -> insert("ENT-002", "SLOT-00", "T1", "2.00", "2.00"));
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        insert("ENT-001", "SLOT-00", "T1", "1.00", "1.50");
        insert("ENT-001", "SLOT-00", "T1", "1.00", "1.50");
        insert("ENT-001", "SLOT-00", "T1", "1.00", "1.50");
        assertEquals(1, countAll());
    }

    @Test
    void slotQueryReturnsCodesInStableOrder() throws SQLException {
        insert("ENT-003", "SLOT-02", "T2", "2.50", "4.00");
        insert("ENT-001", "SLOT-02", "T2", "2.50", "4.00");
        insert("ENT-002", "SLOT-02", "T2", "2.50", "4.00");

        List<String> codes = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY entity_code")) {
            statement.setString(1, "SLOT-02");
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    codes.add(resultSet.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    private void insert(String code, String slot, String tier, String base, String max) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT_SQL)) {
            statement.setString(1, code);
            statement.setString(2, slot);
            statement.setString(3, tier);
            statement.setBigDecimal(4, new BigDecimal(base));
            statement.setBigDecimal(5, new BigDecimal(max));
            statement.setString(6, DIGEST);
            statement.executeUpdate();
        }
    }

    private int countAll() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            assertTrue(resultSet.next());
            return resultSet.getInt(1);
        }
    }

    private int countDistinct(String column) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COUNT(DISTINCT " + column + ") FROM ontology_entity_registry")) {
            assertTrue(resultSet.next());
            return resultSet.getInt(1);
        }
    }
}
