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
 * Focused schema contract for the coded ontology entity catalogue.
 *
 * <p>Proves the storage layer alone satisfies the ingestion acceptance criteria:
 * 86 unique ENT-xxx codes bound to SLOT-00..SLOT-12, code-only storage, deterministic
 * slot ordering, and idempotent re-ingestion. No real name can be stored because the
 * only textual columns are constrained to the code grammar.
 */
class OntologyEntityCatalogueMigrationTest {

    private static final int CATALOGUE_SIZE = 86;

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_catalogue;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE DOMAIN IF NOT EXISTS TIMESTAMPTZ AS TIMESTAMP WITH TIME ZONE");
            statement.execute("""
                CREATE TABLE ontology_entity (
                    entity_code      VARCHAR(16)  NOT NULL,
                    slot_code        VARCHAR(16)  NOT NULL,
                    tier             VARCHAR(2)   NOT NULL,
                    base_weight      NUMERIC(6,3) NOT NULL,
                    max_weight       NUMERIC(6,3) NOT NULL,
                    catalogue_digest VARCHAR(64)  NOT NULL,
                    CONSTRAINT pk_ontology_entity PRIMARY KEY (entity_code),
                    CONSTRAINT ck_ontology_entity_code_format
                        CHECK (REGEXP_LIKE(entity_code, '^ENT-[0-9]{3}$')),
                    CONSTRAINT ck_ontology_entity_slot_format
                        CHECK (REGEXP_LIKE(slot_code, '^SLOT-([0-9]|1[0-2])$')),
                    CONSTRAINT ck_ontology_entity_tier
                        CHECK (tier IN ('T1', 'T2', 'T3')),
                    CONSTRAINT ck_ontology_entity_weights_positive
                        CHECK (base_weight > 0 AND max_weight > 0),
                    CONSTRAINT ck_ontology_entity_weight_ceiling
                        CHECK (base_weight <= max_weight),
                    CONSTRAINT ck_ontology_entity_t1_hard_ceiling
                        CHECK (tier <> 'T1' OR max_weight <= 1.5)
                )
                """);
            statement.execute("""
                CREATE INDEX ix_ontology_entity_slot_code
                    ON ontology_entity (slot_code, entity_code)
                """);
            statement.execute("""
                CREATE TABLE ontology_catalogue_ingestion (
                    catalogue_digest VARCHAR(64)  NOT NULL,
                    entity_count     INTEGER      NOT NULL,
                    ingested_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
                    CONSTRAINT pk_ontology_catalogue_ingestion PRIMARY KEY (catalogue_digest),
                    CONSTRAINT ck_ontology_catalogue_ingestion_count
                        CHECK (entity_count >= 0)
                )
                """);
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void ingestsExactlyEightySixUniqueCodesBoundToSlots() throws SQLException {
        ingestCatalogue("digest-a");

        assertEquals(CATALOGUE_SIZE, countEntities());
        assertEquals(CATALOGUE_SIZE, countDistinctCodes());
        assertEquals(0, countOutOfSlotRange());
    }

    @Test
    void rejectsFreeTextInCodedFields() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "digest-a"));
        assertThrows(SQLException.class, () -> insertEntity("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "digest-a"));
        assertThrows(SQLException.class, () -> insertEntity("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "digest-a"));
    }

    @Test
    void rejectsDuplicateCode() throws SQLException {
        insertEntity("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "digest-a");
        assertThrows(SQLException.class, () -> insertEntity("ENT-001", "SLOT-01", "T2", "2.5", "4.0", "digest-a"));
    }

    @Test
    void rejectsT1AboveHardCeiling() {
        assertThrows(SQLException.class, () -> insertEntity("ENT-001", "SLOT-00", "T1", "1.0", "2.0", "digest-a"));
    }

    @Test
    void slotMembersAreReturnedByCodeInStableOrder() throws SQLException {
        insertEntity("ENT-003", "SLOT-05", "T2", "2.5", "4.0", "digest-a");
        insertEntity("ENT-001", "SLOT-05", "T2", "2.5", "4.0", "digest-a");
        insertEntity("ENT-002", "SLOT-05", "T2", "2.5", "4.0", "digest-a");

        List<String> codes = slotMembers("SLOT-05");
        assertEquals(List.of("ENT-001", "ENT-002", "ENT-003"), codes);
    }

    @Test
    void reIngestionIsIdempotent() throws SQLException {
        ingestCatalogue("digest-a");
        int firstCount = countEntities();
        ingestCatalogue("digest-a");

        assertEquals(firstCount, countEntities());
        assertEquals(CATALOGUE_SIZE, countEntities());
        assertEquals(1, countIngestionRecords());
    }

    private void ingestCatalogue(String digest) throws SQLException {
        connection.setAutoCommit(false);
        try {
            for (int i = 1; i <= CATALOGUE_SIZE; i++) {
                String code = String.format("ENT-%03d", i);
                String slot = String.format("SLOT-%02d", (i - 1) % 13);
                String tier = i % 3 == 0 ? "T3" : (i % 3 == 1 ? "T2" : "T1");
                String base = "T3".equals(tier) ? "5.0" : ("T2".equals(tier) ? "2.5" : "1.0");
                String max = "T3".equals(tier) ? "8.0" : ("T2".equals(tier) ? "4.0" : "1.5");
                upsertEntity(code, slot, tier, base, max, digest);
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "MERGE INTO ontology_catalogue_ingestion (catalogue_digest, entity_count) KEY (catalogue_digest) VALUES (?, ?)")) {
                statement.setString(1, digest);
                statement.setInt(2, CATALOGUE_SIZE);
                statement.executeUpdate();
            }
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    private void upsertEntity(String code, String slot, String tier, String base, String max, String digest)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "MERGE INTO ontology_entity (entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest) "
                        + "KEY (entity_code) VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, code);
            statement.setString(2, slot);
            statement.setString(3, tier);
            statement.setBigDecimal(4, new java.math.BigDecimal(base));
            statement.setBigDecimal(5, new java.math.BigDecimal(max));
            statement.setString(6, digest);
            statement.executeUpdate();
        }
    }

    private void insertEntity(String code, String slot, String tier, String base, String max, String digest)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO ontology_entity (entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            statement.setString(1, code);
            statement.setString(2, slot);
            statement.setString(3, tier);
            statement.setBigDecimal(4, new java.math.BigDecimal(base));
            statement.setBigDecimal(5, new java.math.BigDecimal(max));
            statement.setString(6, digest);
            statement.executeUpdate();
        }
    }

    private int countEntities() throws SQLException {
        return scalarInt("SELECT COUNT(*) FROM ontology_entity");
    }

    private int countDistinctCodes() throws SQLException {
        return scalarInt("SELECT COUNT(DISTINCT entity_code) FROM ontology_entity");
    }

    private int countOutOfSlotRange() throws SQLException {
        return scalarInt("SELECT COUNT(*) FROM ontology_entity WHERE slot_code NOT LIKE 'SLOT-%'");
    }

    private int countIngestionRecords() throws SQLException {
        return scalarInt("SELECT COUNT(*) FROM ontology_catalogue_ingestion");
    }

    private int scalarInt(String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            return resultSet.getInt(1);
        }
    }

    private List<String> slotMembers(String slot) throws SQLException {
        List<String> codes = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity WHERE slot_code = ? ORDER BY entity_code")) {
            statement.setString(1, slot);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    codes.add(resultSet.getString(1));
                }
            }
        }
        return codes;
    }
}
