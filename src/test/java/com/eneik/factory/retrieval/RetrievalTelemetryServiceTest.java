package com.eneik.factory.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RetrievalTelemetryServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-01-01T00:00:00Z");

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        }
    }

    @Autowired
    private RetrievalTelemetryService service;

    @Test
    void storesSelectionsWithWeightsAndTieBreak() {
        service.recordRun("run-1", "q", List.of(
                new RetrievalTelemetryService.SelectionRecord("SLOT-03", 5.0d, "WEIGHT_DESC"),
                new RetrievalTelemetryService.SelectionRecord("SLOT-01", 8.0d, "WEIGHT_DESC")), null);

        List<RetrievalSelection> selections = service.selectionsForRun("run-1");
        assertThat(selections).hasSize(2);
        assertThat(selections.get(0).getSlotId()).isEqualTo("SLOT-01");
        assertThat(selections.get(0).getEffectiveWeight()).isEqualTo(8.0d);
        assertThat(selections.get(0).getTieBreak()).isEqualTo("WEIGHT_DESC");
    }

    @Test
    void failedSlotMarksRunDegraded() {
        RetrievalRun run = service.recordRun("run-2", "q",
                List.of(new RetrievalTelemetryService.SelectionRecord("SLOT-02", 2.5d, "WEIGHT_DESC")),
                "SLOT-07");

        assertThat(run.getStatus()).isEqualTo(RetrievalRun.Status.DEGRADED);
        assertThat(run.getDegradedReason()).contains("SLOT-07");
        assertThat(service.selectionsForRun("run-2"))
                .anyMatch(s -> s.getSlotId().equals("SLOT-07") && s.isFailed());
    }

    @Test
    void purgeRemovesOldRunsWithoutOrphaningNewerOnes() {
        service.recordRun("old-run", "q",
                List.of(new RetrievalTelemetryService.SelectionRecord("SLOT-01", 1.0d, "WEIGHT_DESC")), null);
        service.recordRun("new-run", "q",
                List.of(new RetrievalTelemetryService.SelectionRecord("SLOT-02", 1.0d, "WEIGHT_DESC")), null);

        int purged = service.purgeOlderThan(FIXED_NOW.plusSeconds(1));

        assertThat(purged).isEqualTo(2);
        assertThat(service.selectionsForRun("new-run")).isEmpty();
    }
}
