package com.eneik.factory.persistence;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Wires the run persistence slice. */
@Configuration
public class RunPersistenceConfiguration {

    @Bean
    public RunRepository runRepository(JdbcTemplate jdbcTemplate) {
        return new JdbcRunRepository(jdbcTemplate);
    }
}
