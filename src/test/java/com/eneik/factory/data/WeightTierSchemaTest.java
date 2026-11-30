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
 * <p>Verifies that tier ordering is a stored fact (BARCAN-TAG-08): the tier table
 * carries the canonical base/max weights, the T1 hard ceiling is enforced by the
 * database itself, and invalid entity rows are rejected deterministically.
 */
class WeightTierSchemaTest {

    private static final String TIER_DDL =
            "CREATE TABLE weight_tier ("
            + " tier_code VARCHAR(2) NOT NULL PRIMARY KEY,"
            + " base_weight NUMERIC(4,2) NOT NULL,"
            + " max_weight NUMERIC(4,2) NOT NULL,"
            + " CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1','T2','T3')),"
            + " CONSTRAINT ck_weight_tier_positive CHECK (base_weight > 0 AND max_weight > 0),"
            + " CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight),"
            + " CONSTRAINT ck_weight_tier_t1_ceiling CHECK (tier_code <> 'T1' OR max_weight <= 1.5)"
            + ")";

    private static final String ENTITY_DDL =
            "CREATE TABLE weighted_entity ("
            + " entity_code VARCHAR(128) NOT NULL PRIMARY KEY,"
            + " tier_code VARCHAR(2) NOT NULL,"
            + " base_weight NUMERIC(4,2) NOT NULL,"
            + " max_weight NUMERIC(4,2) NOT NULL,"
            + " CONSTRAINT fk_weighted_entity_tier FOREIGN KEY (tier_code) REFERENCES weight_tier (tier_code),"
            + " CONSTRAINT ck_weighted_entity_positive CHECK (base_weight > 0 AND max_weight > 0),"
            + " CONSTRAINT ck_weighted_entity_base_le_max CHECK (base_weight <= max_weight),"
            + " CONSTRAINT ck_weighted_entity_within_tier_ceiling CHECK (max_weight <= 8.0)"
            + ")";

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weighttier;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute(TIER_DDL);
            st.execute(ENTITY_DDL);
            st.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES"
                    + " ('T1', 1.0, 1.5), ('T2', 2.5, 4.0), ('T3', 5.0, 8.0)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @Test
    void tierTableCarriesCanonicalWeights() throws SQLException {
        Map<String, BigDecimal[]> tiers = new HashMap<>();
        try (Statement st = connection.createStatement();
                ResultSet rs = st.executeQuery(
                        "SELECT tier_code, base_weight, max_weight FROM weight_tier")) {
            while (rs.next()) {
                tiers.put(rs.getString(1),
                        new BigDecimal[] {rs.getBigDecimal(2), rs.getBigDecimal(3)});
            }
        }
        assertEquals(3, tiers.size());
        assertTier(tiers, "T1", "1.0", "1.5");
        assertTier(tiers, "T2", "2.5", "4.0");
        assertTier(tiers, "T3", "5.0", "8.0");
    }

    @Test
    void tierOrderingIsAStoredFact() throws SQLException {
        try (Statement st = connection.createStatement();
                ResultSet rs = st.executeQuery(
                        "SELECT tier_code FROM weight_tier ORDER BY base_weight DESC")) {
            assertTrue(rs.next());
            assertEquals("T3", rs.getString(1));
            assertTrue(rs.next());
            assertEquals("T2", rs.getString(1));
            assertTrue(rs.next());
            assertEquals("T1", rs.getString(1));
        }
    }

    @Test
    void t1CeilingIsEnforcedByTheDatabase() {
        SQLException failure = assertThrows(SQLException.class, () -> execute(
                "INSERT INTO weight_tier (tier_code, base_weight, max_weight)"
                        + " VALUES ('T1', 1.0, 2.0)"));
        assertTrue(failure.getMessage().toLowerCase().contains("check"));
    }

    @Test
    void unknownTierIsRejected() {
        assertThrows(SQLException.class, () -> execute(
                "INSERT INTO weighted_entity (entity_code, tier_code, base_weight, max_weight)"
                        + " VALUES ('ENT-UNKNOWN', 'T9', 1.0, 1.5)"));
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejected() {
        assertThrows(SQLException.class, () -> execute(
                "INSERT INTO weighted_entity (entity_code, tier_code, base_weight, max_weight)"
                        + " VALUES ('ENT-BAD', 'T2', 5.0, 4.0)"));
    }

    @Test
    void validEntityRowIsAccepted() throws SQLException {
        execute("INSERT INTO weighted_entity (entity_code, tier_code, base_weight, max_weight)"
                + " VALUES ('ENT-OK', 'T3', 5.0, 8.0)");
        try (Statement st = connection.createStatement();
                ResultSet rs = st.executeQuery(
                        "SELECT tier_code FROM weighted_entity WHERE entity_code = 'ENT-OK'")) {
            assertTrue(rs.next());
            assertEquals("T3", rs.getString(1));
        }
    }

    private void execute(String sql) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute(sql);
        }
    }

    private static void assertTier(
            Map<String, BigDecimal[]> tiers, String code, String base, String max) {
        BigDecimal[] weights = tiers.get(code);
        assertTrue(weights != null, "missing tier " + code);
        assertEquals(0, new BigDecimal(base).compareTo(weights[0]), code + " base weight");
        assertEquals(0, new BigDecimal(max).compareTo(weights[1]), code + " max weight");
    }
}
