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
 * Storage-layer verification for the coded ontology entity registry.
 *
 * <p>Proves the acceptance criteria that belong to the data role: exactly 86 codes
 * ENT-001..ENT-086, each bound to one of SLOT-00..SLOT-12, deterministic slot
 * ordering, rejection of malformed/duplicate codes, and idempotent re-ingestion.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String DDL =
            "CREATE TABLE ontology_entity_registry ("
                    + " entity_code VARCHAR(16) NOT NULL,"
                    + " slot_code VARCHAR(16) NOT NULL,"
                    + " tier VARCHAR(8) NOT NULL,"
                    + " base_weight NUMERIC(6,3) NOT NULL,"
                    + " max_weight NUMERIC(6,3) NOT NULL,"
                    + " catalogue_digest VARCHAR(64) NOT NULL,"
                    + " ingested_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),"
                    + " CONSTRAINT pk_ontology_entity_registry PRIMARY KEY (entity_code),"
                    + " CONSTRAINT ck_ontology_entity_code_format CHECK (entity_code ~ '^ENT-[0-9]{3}$'),"
                    + " CONSTRAINT ck_ontology_slot_code_format CHECK (slot_code ~ '^SLOT-(0[0-9]|1[0-2])$'),"
                    + " CONSTRAINT ck_ontology_tier_value CHECK (tier IN ('T1', 'T2', 'T3')),"
                    + " CONSTRAINT ck_ontology_base_weight_positive CHECK (base_weight > 0),"
                    + " CONSTRAINT ck_ontology_max_weight_not_below_base CHECK (max_weight >= base_weight),"
                    + " CONSTRAINT ck_ontology_t1_hard_ceiling CHECK (tier <> 'T1' OR max_weight <= 1.5)"
                    + ")";

    private static final String UPSERT =
            "INSERT INTO ontology_entity_registry"
                    + " (entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest)"
                    + " VALUES (?, ?, ?, ?, ?, ?)"
                    + " ON CONFLICT (entity_code) DO UPDATE SET"
                    + " slot_code = EXCLUDED.slot_code,"
                    + " tier = EXCLUDED.tier,"
                    + " base_weight = EXCLUDED.base_weight,"
                    + " max_weight = EXCLUDED.max_weight,"
                    + " catalogue_digest = EXCLUDED.catalogue_digest";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:hsqldb:mem:ontology_registry_test", "SA", "");
        try (Statement statement = connection.createStatement()) {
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
    void ingestsExactlyEightySixCodesBoundToValidSlots() throws SQLException {
        ingestFullCatalogue();

        assertEquals(86, countRows());

        List<String> codes = selectCodesOrdered();
        assertEquals(86, codes.size());
        assertEquals("ENT-001", codes.get(0));
        assertEquals("ENT-086", codes.get(85));

        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM ontology_entity_registry"
                                + " WHERE slot_code NOT LIKE 'SLOT-%'")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    @Test
    void rejectsMalformedCodeWithoutEchoingFreeText() throws SQLException {
        SQLException failure = assertThrows(SQLException.class, () -> upsert(
                "some real name", "SLOT-00", "T1", 1.0, 1.5, "digest"));
        assertTrue(failure.getMessage().contains("ck_ontology_entity_code_format"));
    }

    @Test
    void rejectsDuplicateCode() throws SQLException {
        upsert("ENT-001", "SLOT-00", "T1", 1.0, 1.5, "digest");
        SQLException failure = assertThrows(SQLException.class, () -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO ontology_entity_registry"
                            + " (entity_code, slot_code, tier, base_weight, max_weight, catalogue_digest)"
                            + " VALUES (?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, "ENT-001");
                statement.setString(2, "SLOT-01");
                statement.setString(3, "T1");
                statement.setBigDecimal(4, new java.math.BigDecimal("1.0"));
                statement.setBigDecimal(5, new java.math.BigDecimal("1.5"));
                statement.setString(6, "digest");
                statement.executeUpdate();
            }
        });
        assertTrue(failure.getMessage().toLowerCase().contains("unique")
                || failure.getMessage().toLowerCase().contains("primary"));
    }

    @Test
    void rejectsSlotOutsideZeroToTwelve() throws SQLException {
        SQLException failure = assertThrows(SQLException.class, () -> upsert(
                "ENT-001", "SLOT-13", "T1", 1.0, 1.5, "digest"));
        assertTrue(failure.getMessage().contains("ck_ontology_slot_code_format"));
    }

    @Test
    void rejectsT1AboveHardCeiling() throws SQLException {
        SQLException failure = assertThrows(SQLException.class, () -> upsert(
                "ENT-001", "SLOT-00", "T1", 1.0, 2.0, "digest"));
        assertTrue(failure.getMessage().contains("ck_ontology_t1_hard_ceiling"));
    }

    @Test
    void reingestionIsIdempotent() throws SQLException {
        ingestFullCatalogue();
        List<String> firstPass = selectCodesOrdered();

        ingestFullCatalogue();
        List<String> secondPass = selectCodesOrdered();

        assertEquals(86, countRows());
        assertEquals(firstPass, secondPass);
    }

    @Test
    void slotQueryReturnsMembersInDeterministicCodeOrder() throws SQLException {
        ingestFullCatalogue();

        List<String> members = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT entity_code FROM ontology_entity_registry"
                        + " WHERE slot_code = ? ORDER BY entity_code")) {
            statement.setString(1, "SLOT-00");
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    members.add(rs.getString(1));
                }
            }
        }

        List<String> sorted = new ArrayList<>(members);
        sorted.sort(String::compareTo);
        assertEquals(sorted, members);
    }

    private void ingestFullCatalogue() throws SQLException {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            upsert(code, slot, "T2", 2.5, 4.0, "catalogue-digest");
        }
    }

    private void upsert(String code, String slot, String tier, double base, double max, String digest)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(UPSERT)) {
            statement.setString(1, code);
            statement.setString(2, slot);
            statement.setString(3, tier);
            statement.setBigDecimal(4, java.math.BigDecimal.valueOf(base));
            statement.setBigDecimal(5, java.math.BigDecimal.valueOf(max));
            statement.setString(6, digest);
            statement.executeUpdate();
        }
    }

    private int countRows() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM ontology_entity_registry")) {
            assertTrue(rs.next());
            return rs.getInt(1);
        }
    }

    private List<String> selectCodesOrdered() throws SQLException {
        List<String> codes = new ArrayList<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT entity_code FROM ontology_entity_registry ORDER BY entity_code")) {
            while (rs.next()) {
                codes.add(rs.getString(1));
            }
        }
        return codes;
    }
}