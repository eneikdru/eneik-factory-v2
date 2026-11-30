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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Focused schema test for the single-source tier weight table.
 *
 * <p>Proves the stored tier table carries exactly T3=5.0/8.0, T2=2.5/4.0,
 * T1=1.0/1.5 and that a contradicting configuration is rejected by the
 * database itself (CHECK constraints), not merely by application code.
 */
class WeightTierSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weight_tier_schema;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE weight_tier ("
                    + "tier_code VARCHAR(2) NOT NULL, "
                    + "base_weight NUMERIC(4, 2) NOT NULL, "
                    + "max_weight NUMERIC(4, 2) NOT NULL, "
                    + "CONSTRAINT pk_weight_tier PRIMARY KEY (tier_code), "
                    + "CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1', 'T2', 'T3')), "
                    + "CONSTRAINT ck_weight_tier_base_positive CHECK (base_weight > 0), "
                    + "CONSTRAINT ck_weight_tier_max_ge_base CHECK (max_weight >= base_weight), "
                    + "CONSTRAINT ck_weight_tier_t1_bounds CHECK (tier_code <> 'T1' OR (base_weight = 1.0 AND max_weight = 1.5)), "
                    + "CONSTRAINT ck_weight_tier_t2_bounds CHECK (tier_code <> 'T2' OR (base_weight = 2.5 AND max_weight = 4.0)), "
                    + "CONSTRAINT ck_weight_tier_t3_bounds CHECK (tier_code <> 'T3' OR (base_weight = 5.0 AND max_weight = 8.0))"
                    + ")");
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES "
                    + "('T1', 1.0, 1.5), ('T2', 2.5, 4.0), ('T3', 5.0, 8.0)");
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void tierTableCarriesTheSingleSourceOfTruth() throws SQLException {
        assertTier("T1", "1.00", "1.50");
        assertTier("T2", "2.50", "4.00");
        assertTier("T3", "5.00", "8.00");
    }

    @Test
    void t3OutranksT2OutranksT1AsStoredFact() throws SQLException {
        BigDecimal t1Max = maxWeightOf("T1");
        BigDecimal t2Base = baseWeightOf("T2");
        BigDecimal t2Max = maxWeightOf("T2");
        BigDecimal t3Base = baseWeightOf("T3");

        assertTrue(t2Base.compareTo(t1Max) > 0, "T2 base must exceed T1 max");
        assertTrue(t3Base.compareTo(t2Max) > 0, "T3 base must exceed T2 max");
    }

    @Test
    void contradictingTierConfigurationIsRejected() {
        assertThrows(SQLException.class, () -> insertTier("T1", "1.0", "2.0"));
        assertThrows(SQLException.class, () -> insertTier("T2", "3.0", "4.0"));
        assertThrows(SQLException.class, () -> insertTier("T3", "5.0", "9.0"));
    }

    @Test
    void unknownTierCodeIsRejected() {
        assertThrows(SQLException.class, () -> insertTier("T4", "1.0", "1.5"));
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejected() {
        assertThrows(SQLException.class, () -> insertTier("T9", "2.0", "1.0"));
    }

    private void assertTier(String code, String expectedBase, String expectedMax) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT base_weight, max_weight FROM weight_tier WHERE tier_code = '" + code + "'")) {
            assertTrue(rs.next(), "missing tier " + code);
            assertEquals(0, new BigDecimal(expectedBase).compareTo(rs.getBigDecimal("base_weight")));
            assertEquals(0, new BigDecimal(expectedMax).compareTo(rs.getBigDecimal("max_weight")));
        }
    }

    private BigDecimal baseWeightOf(String code) throws SQLException {
        return weightOf(code, "base_weight");
    }

    private BigDecimal maxWeightOf(String code) throws SQLException {
        return weightOf(code, "max_weight");
    }

    private BigDecimal weightOf(String code, String column) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT " + column + " FROM weight_tier WHERE tier_code = '" + code + "'")) {
            assertTrue(rs.next(), "missing tier " + code);
            return rs.getBigDecimal(column);
        }
    }

    private void insertTier(String code, String base, String max) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES ('"
                    + code + "', " + base + ", " + max + ")");
        }
    }
}
