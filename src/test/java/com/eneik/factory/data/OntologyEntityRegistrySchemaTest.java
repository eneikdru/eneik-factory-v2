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
 * Focused schema test for the ontology entity registry migration.
 *
 * <p>Proves the storage-level invariants required by the ingestion slice:
 * unique ENT-xxx codes, slot binding restricted to SLOT-00..SLOT-12, rejection of
 * free text in coded fields, deterministic slot-ordered reads, and idempotent
 * re-ingestion through an upsert on the primary key.
 */
class OntologyEntityRegistrySchemaTest {

    private static final String MIGRATION =
            "src/main/resources/db/migration/V20261129231506472__create_ontology_entity_registry.sql";

    private Connection connection;

    @BeforeEach
    void setUp() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:ontology_registry;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP ALL OBJECTS");
        }
        applyMigration();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }

    private void applyMigration() throws Exception {
        String sql = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of(MIGRATION)));
        // H2 does not understand PostgreSQL regex operators or COMMENT ON; translate the
        // two constructs the schema relies on so the constraints themselves are exercised.
        sql = sql.replaceAll("(?s)COMMENT ON [^;]+;", "");
        sql = sql.replace("~ '^ENT-[0-9]{3}$'", "REGEXP_LIKE(code, '^ENT-[0-9]{3}$')");
        sql = sql.replace("~ '^SLOT-(0[0-9]|1[0-2])$'", "REGEXP_LIKE(slot_code, '^SLOT-(0[0-9]|1[0-2])$')");
        try (Statement statement = connection.createStatement()) {
            for (String part : sql.split(";")) {
                if (!part.isBlank()) {
                    statement.execute(part);
                }
            }
        }
    }

    private void upsert(String code, String slot, String tier, String base, String max, String hash)
            throws SQLException {
        String sql = "MERGE INTO ontology_entity_registry "
                + "(code, slot_code, tier, base_weight, max_weight, catalogue_hash) "
                + "KEY (code) VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, code);
            ps.setString(2, slot);
            ps.setString(3, tier);
            ps.setBigDecimal(4, new java.math.BigDecimal(base));
            ps.setBigDecimal(5, new java.math.BigDecimal(max));
            ps.setString(6, hash);
            ps.executeUpdate();
        }
    }

    private long count() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM ontology_entity_registry")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    @Test
    void acceptsEightySixUniqueCodesBoundToSlots() throws Exception {
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % 13);
            upsert(code, slot, "T2", "2.5", "4.0", "hash-86");
        }
        assertEquals(86L, count());
    }

    @Test
    void rejectsDuplicateCode() throws Exception {
        upsert("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "hash-a");
        // A plain INSERT of the same code must violate the primary key.
        assertThrows(SQLException.class, () -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO ontology_entity_registry "
                            + "(code, slot_code, tier, base_weight, max_weight, catalogue_hash) "
                            + "VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, "ENT-001");
                ps.setString(2, "SLOT-01");
                ps.setString(3, "T3");
                ps.setBigDecimal(4, new java.math.BigDecimal("5.0"));
                ps.setBigDecimal(5, new java.math.BigDecimal("8.0"));
                ps.setString(6, "hash-b");
                ps.executeUpdate();
            }
        });
    }

    @Test
    void rejectsFreeTextInCodedFields() throws Exception {
        assertThrows(SQLException.class,
                () -> upsert("Alice Example", "SLOT-00", "T1", "1.0", "1.5", "hash-c"));
        assertThrows(SQLException.class,
                () -> upsert("ENT-002", "Slot Zero", "T1", "1.0", "1.5", "hash-d"));
        assertThrows(SQLException.class,
                () -> upsert("ENT-003", "SLOT-13", "T1", "1.0", "1.5", "hash-e"));
        assertEquals(0L, count());
    }

    @Test
    void rejectsWeightAboveMaxAndUnknownTier() throws Exception {
        assertThrows(SQLException.class,
                () -> upsert("ENT-004", "SLOT-02", "T1", "2.0", "1.5", "hash-f"));
        assertThrows(SQLException.class,
                () -> upsert("ENT-005", "SLOT-02", "T9", "1.0", "1.5", "hash-g"));
        assertEquals(0L, count());
    }

    @Test
    void slotQueryReturnsCodesInDeterministicOrder() throws Exception {
        upsert("ENT-010", "SLOT-03", "T2", "2.5", "4.0", "hash-h");
        upsert("ENT-002", "SLOT-03", "T2", "2.5", "4.0", "hash-h");
        upsert("ENT-007", "SLOT-03", "T2", "2.5", "4.0", "hash-h");
        List<String> codes = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT code FROM ontology_entity_registry WHERE slot_code = ? ORDER BY code")) {
            ps.setString(1, "SLOT-03");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    codes.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("ENT-002", "ENT-007", "ENT-010"), codes);
    }

    @Test
    void reingestionIsIdempotent() throws Exception {
        upsert("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "hash-i");
        upsert("ENT-002", "SLOT-01", "T2", "2.5", "4.0", "hash-i");
        long first = count();
        upsert("ENT-001", "SLOT-00", "T3", "5.0", "8.0", "hash-i");
        upsert("ENT-002", "SLOT-01", "T2", "2.5", "4.0", "hash-i");
        assertEquals(first, count());
        assertEquals(2L, count());
        assertTrue(first == 2L);
    }
}
