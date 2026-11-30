package com.eneik.retrieval;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class RetrievalClockConfig {

    @Bean
    public Clock retrievalClock() {
        return Clock.systemUTC();
    }
}
