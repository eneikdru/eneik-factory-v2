package com.eneik.factory.weights;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * JDBC-backed {@link WeightedEntityRepository} that reads only the current
 * snapshot table ({@code entity_weight}) for the requested tier and never
 * scans {@code entity_weight_history}.
 */
@Repository
public class JdbcWeightedEntityRepository implements WeightedEntityRepository {

    static final String SELECT_BY_TIER_SQL = """
            SELECT entity_id, tier, effective_weight
            FROM entity_weight
            WHERE tier = ?
            ORDER BY effective_weight DESC, entity_id ASC
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcWeightedEntityRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public List<WeightedEntity> findByTier(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        return jdbcTemplate.query(SELECT_BY_TIER_SQL, JdbcWeightedEntityRepository::mapRow, tier.name());
    }

    private static WeightedEntity mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WeightedEntity(
                rs.getString("entity_id"),
                Tier.fromWireName(rs.getString("tier")),
                rs.getDouble("effective_weight"));
    }
}
