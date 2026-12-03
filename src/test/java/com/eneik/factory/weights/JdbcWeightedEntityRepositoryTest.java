package com.eneik.factory.weights;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcWeightedEntityRepositoryTest {

    @Test
    @SuppressWarnings("unchecked")
    void findByTierQueriesCurrentEntityWeightTableWithoutHistory() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        List<WeightedEntity> expected = List.of(new WeightedEntity("ENT-001", Tier.T3, 7.5));
        when(jdbcTemplate.query(any(String.class), any(RowMapper.class), eq("T3"))).thenReturn(expected);

        JdbcWeightedEntityRepository repository = new JdbcWeightedEntityRepository(jdbcTemplate);
        List<WeightedEntity> actual = repository.findByTier(Tier.T3);

        assertEquals(expected, actual);
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), eq("T3"));
        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("FROM entity_weight"));
        assertTrue(sql.contains("WHERE tier = ?"));
        assertFalse(sql.contains("entity_weight_history"));
    }
}
