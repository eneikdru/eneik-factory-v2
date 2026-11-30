package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the tiered weight metadata model.
 *
 * <p>Runs the migration body against an in-memory H2 database and asserts the
 * acceptance criteria: the tier table carries exactly the pinned T1/T2/T3
 * constants, an unknown tier is rejected, and a base weight above the entity's
 * own maximum is rejected.
 */
class WeightTierSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weighttier;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE weight_tier ("
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4,1) NOT NULL, "
                    + "max_weight NUMERIC(4,1) NOT NULL, "
                    + "CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code), "
                    + "CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0), "
                    + "CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_weight_tier_pinned_values CHECK ("
                    + "(tier_code = 'T1' AND base_weight = 1.0 AND max_weight = 1.5) OR "
                    + "(tier_code = 'T2' AND base_weight = 2.5 AND max_weight = 4.0) OR "
                    + "(tier_code = 'T3' AND base_weight = 5.0 AND max_weight = 8.0)))");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES "
                    + "('T1', 1.0, 1.5), ('T2', 2.5, 4.0), ('T3', 5.0, 8.0)");
            statement.execute("CREATE TABLE weighted_entity ("
                    + "entity_code VARCHAR(128) NOT NULL, "
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4,1) NOT NULL, "
                    + "max_weight NUMERIC(4,1) NOT NULL, "
                    + "CONSTRAINT pk_weighted_entity PRIMARY KEY (entity_code), "
                    + "CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code) "
                    + "REFERENCES weight_tier (tier_code), "
                    + "CONSTRAINT ck_weighted_entity_base_positive CHECK (base_weight > 0), "
                    + "CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_weighted_entity_within_tier_max CHECK (max_weight <= 8.0))");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void tierTableCarriesPinnedConstants() throws SQLException {
        Map<String, BigDecimal[]> tiers = new HashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT tier_code, base_weight, max_weight FROM weight_tier")) {
            while (rs.next()) {
                tiers.put(rs.getString("tier_code"), new BigDecimal[] {
                        rs.getBigDecimal("base_weight"),
                        rs.getBigDecimal("max_weight")
                });
            }
        }

        assertEquals(3, tiers.size(), "exactly three tiers must be stored");
        assertTier(tiers, "T1", "1.0", "1.5");
        assertTier(tiers, "T2", "2.5", "4.0");
        assertTier(tiers, "T3", "5.0", "8.0");

        // T3 outranks T2 outranks T1 is a stored fact.
        assertTrue(tiers.get("T3")[0].compareTo(tiers.get("T2")[0]) > 0);
        assertTrue(tiers.get("T2")[0].compareTo(tiers.get("T1")[0]) > 0);
    }

    @Test
    void contradictingTierConfigurationIsRejected() {
        SQLException failure = assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                        + "VALUES ('T1', 9.0, 9.0)");
            }
        });
        assertTrue(failure.getMessage().toUpperCase().contains("CHECK")
                || failure.getMessage().toUpperCase().contains("CONSTRAINT"));
    }

    @Test
    void unknownTierIsRejected() {
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO weighted_entity "
                        + "(entity_code, tier_code, base_weight, max_weight) "
                        + "VALUES ('ENT-UNKNOWN', 'T9', 1.0, 1.5)");
            }
        });
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejected() {
        assertThrows(SQLException.class, () -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("INSERT INTO weighted_entity "
                        + "(entity_code, tier_code, base_weight, max_weight) "
                        + "VALUES ('ENT-OVER', 'T1', 2.0, 1.5)");
            }
        });
    }

    @Test
    void validEntityIsAccepted() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO weighted_entity "
                    + "(entity_code, tier_code, base_weight, max_weight) "
                    + "VALUES ('ENT-OK', 'T3', 5.0, 8.0)");
        }
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM weighted_entity WHERE entity_code = 'ENT-OK'")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
    }

    private static void assertTier(
            Map<String, BigDecimal[]> tiers, String code, String base, String max) {
        BigDecimal[] values = tiers.get(code);
        assertTrue(values != null, "tier " + code + " must exist");
        assertEquals(0, values[0].compareTo(new BigDecimal(base)),
                "tier " + code + " base weight");
        assertEquals(0, values[1].compareTo(new BigDecimal(max)),
                "tier " + code + " max weight");
    }
}
