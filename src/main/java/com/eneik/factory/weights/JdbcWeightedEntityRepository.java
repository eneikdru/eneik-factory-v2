package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * JDBC read adapter for current entity weights.
 *
 * <p>Queries only the current-state {@code entity_weight} projection filtered by
 * tier so large registries never load {@code entity_weight_history} rows.</p>
 */
@Repository
public class JdbcWeightedEntityRepository implements WeightedEntityRepository {

    private static final String FIND_BY_TIER_SQL =
            "SELECT entity_id, tier, effective_weight "
                    + "FROM entity_weight "
                    + "WHERE tier = ? "
                    + "ORDER BY effective_weight DESC, entity_id ASC";

    private final JdbcTemplate jdbcTemplate;

    public JdbcWeightedEntityRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate");
    }

    @Override
    public List<WeightedEntity> findByTier(Tier tier) {
        Objects.requireNonNull(tier, "tier");
        return jdbcTemplate.query(
                FIND_BY_TIER_SQL,
                (rs, rowNum) -> new WeightedEntity(
                        rs.getString("entity_id"),
                        Tier.fromWireName(rs.getString("tier")),
                        rs.getDouble("effective_weight")),
                tier.name());
    }
}
