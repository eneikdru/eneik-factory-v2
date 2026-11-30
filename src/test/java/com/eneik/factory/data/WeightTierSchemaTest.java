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
 * Focused schema test for the tiered weight metadata model.
 *
 * <p>Verifies the single-source tier table values and the base&lt;=max invariant
 * that makes an inconsistent entity fail deterministically at ingestion.
 */
class WeightTierSchemaTest {

    private Connection connection;

    @BeforeEach
    void setUp() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:weighttier;DB_CLOSE_DELAY=-1");
        try (Statement st = connection.createStatement()) {
            st.execute("CREATE TABLE weight_tier ("
                    + "tier_code VARCHAR(2) NOT NULL PRIMARY KEY, "
                    + "base_weight NUMERIC(4,1) NOT NULL, "
                    + "max_weight NUMERIC(4,1) NOT NULL, "
                    + "CONSTRAINT ck_weight_tier_code CHECK (tier_code IN ('T1','T2','T3')), "
                    + "CONSTRAINT ck_weight_tier_base_le_max CHECK (base_weight <= max_weight), "
                    + "CONSTRAINT ck_weight_tier_values CHECK ("
                    + "  (tier_code = 'T1' AND base_weight = 1.0 AND max_weight = 1.5) OR "
                    + "  (tier_code = 'T2' AND base_weight = 2.5 AND max_weight = 4.0) OR "
                    + "  (tier_code = 'T3' AND base_weight = 5.0 AND max_weight = 8.0)))");
            st.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) VALUES "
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
    void tierTableCarriesTheCanonicalBaseAndMaxWeights() throws SQLException {
        assertTier("T1", "1.0", "1.5");
        assertTier("T2", "2.5", "4.0");
        assertTier("T3", "5.0", "8.0");
    }

    @Test
    void tierOrderingIsStoredNotAssumed() throws SQLException {
        BigDecimal t1Max = readMax("T1");
        BigDecimal t2Base = readBase("T2");
        BigDecimal t2Max = readMax("T2");
        BigDecimal t3Base = readBase("T3");
        assertTrue(t2Base.compareTo(t1Max) > 0, "T2 base must outrank T1 max");
        assertTrue(t3Base.compareTo(t2Max) > 0, "T3 base must outrank T2 max");
    }

    @Test
    void contradictingTierConfigurationFailsValidation() {
        SQLException ex = assertThrows(SQLException.class, () -> {
            try (Statement st = connection.createStatement()) {
                st.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                        + "VALUES ('T1', 9.0, 9.0)");
            }
        });
        assertTrue(ex.getMessage().toLowerCase().contains("check")
                || ex.getMessage().toLowerCase().contains("constraint"));
    }

    @Test
    void baseWeightAboveOwnMaximumIsRejected() {
        SQLException ex = assertThrows(SQLException.class, () -> {
            try (Statement st = connection.createStatement()) {
                st.execute("INSERT INTO weight_tier (tier_code, base_weight, max_weight) "
                        + "VALUES ('T2', 5.0, 4.0)");
            }
        });
        assertTrue(ex.getMessage().toLowerCase().contains("check")
                || ex.getMessage().toLowerCase().contains("constraint"));
    }

    private void assertTier(String code, String expectedBase, String expectedMax) throws SQLException {
        assertEquals(0, readBase(code).compareTo(new BigDecimal(expectedBase)),
                "base weight for " + code);
        assertEquals(0, readMax(code).compareTo(new BigDecimal(expectedMax)),
                "max weight for " + code);
    }

    private BigDecimal readBase(String code) throws SQLException {
        return readColumn(code, "base_weight");
    }

    private BigDecimal readMax(String code) throws SQLException {
        return readColumn(code, "max_weight");
    }

    private BigDecimal readColumn(String code, String column) throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT " + column + " FROM weight_tier WHERE tier_code = '" + code + "'")) {
            assertTrue(rs.next(), "missing tier " + code);
            return rs.getBigDecimal(1);
        }
    }
}
