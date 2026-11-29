package com.eneik.generated.retrieval;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryRetrievalDecisionStoreTest {

    private static final Instant RUN_TIME = Instant.parse("2026-11-29T22:34:29Z");
    private static final String TIE_BREAK = RetrievalRunRecord.TIE_BREAK_WEIGHT_DESC_RANK_ASC;

    private final InMemoryRetrievalDecisionStore store = new InMemoryRetrievalDecisionStore();

    @Test
    void storesSelectedSlotsWithWeightsAndTieBreak() {
        store.save(run("run-1", RUN_TIME,
                List.of(selection("SLOT-03", 2, 1.5d),
                        selection("SLOT-01", 0, 5.0d),
                        selection("SLOT-02", 1, 2.5d)),
                Set.of()));

        RetrievalRunRecord loaded = store.findByRunId("run-1").orElseThrow();

        assertThat(loaded.tieBreak()).isEqualTo(TIE_BREAK);
        assertThat(loaded.createdAt()).isEqualTo(RUN_TIME);
        assertThat(loaded.degraded()).isFalse();
        assertThat(loaded.failedSlotIds()).isEmpty();
        assertThat(loaded.selections())
                .extracting(RetrievalSelection::slotId)
                .containsExactly("SLOT-01", "SLOT-02", "SLOT-03");
        assertThat(loaded.selections())
                .extracting(RetrievalSelection::effectiveWeight)
                .containsExactly(5.0d, 2.5d, 1.5d);
    }

    @Test
    void equalWeightsAreBrokenByRankPositionThenSlotId() {
        store.save(run("run-ties", RUN_TIME,
                List.of(selection("SLOT-08", 3, 2.5d),
                        selection("SLOT-05", 1, 2.5d),
                        selection("SLOT-06", 1, 2.5d)),
                Set.of()));

        assertThat(store.findSelectionsByRunId("run-ties"))
                .extracting(RetrievalSelection::slotId)
                .containsExactly("SLOT-05", "SLOT-06", "SLOT-08");
    }

    @Test
    void failedSlotLoadIsRecordedAndRunIsDegradedNotFailed() {
        store.save(run("run-degraded", RUN_TIME,
                List.of(selection("SLOT-00", 0, 8.0d)),
                Set.of("SLOT-07")));

        RetrievalRunRecord loaded = store.findByRunId("run-degraded").orElseThrow();

        assertThat(loaded.degraded()).isTrue();
        assertThat(loaded.failedSlotIds()).containsExactly("SLOT-07");
        assertThat(loaded.selections())
                .extracting(RetrievalSelection::slotId)
                .containsExactly("SLOT-00");
    }

    @Test
    void unknownRunYieldsEmptyResults() {
        assertThat(store.findByRunId("nope")).isEmpty();
        assertThat(store.findSelectionsByRunId("nope")).isEmpty();
    }

    @Test
    void purgeDropsExpiredRunsAndTheirSelectionsButKeepsNewerRunsIntact() {
        store.save(run("run-old", Instant.parse("2026-01-01T00:00:00Z"),
                List.of(selection("SLOT-01", 0, 5.0d), selection("SLOT-02", 1, 2.5d)), Set.of()));
        store.save(run("run-new", Instant.parse("2026-11-01T00:00:00Z"),
                List.of(selection("SLOT-03", 0, 6.0d)), Set.of("SLOT-09")));

        int purged = store.purgeOlderThan(Instant.parse("2026-06-01T00:00:00Z"));

        assertThat(purged).isEqualTo(1);
        assertThat(store.findByRunId("run-old")).isEmpty();
        assertThat(store.findSelectionsByRunId("run-old")).isEmpty();
        assertThat(store.findSelectionsByRunId("run-new"))
                .extracting(RetrievalSelection::slotId)
                .containsExactly("SLOT-03");
        assertThat(store.findByRunId("run-new").orElseThrow().failedSlotIds()).containsExactly("SLOT-09");
    }

    @Test
    void purgeExpiredUsesTheInjectedClock() {
        Clock clock = Clock.fixed(RUN_TIME, ZoneOffset.UTC);
        store.save(run("run-stale", RUN_TIME.minus(Duration.ofDays(40)),
                List.of(selection("SLOT-04", 0, 4.0d)), Set.of()));
        store.save(run("run-fresh", RUN_TIME.minus(Duration.ofDays(5)),
                List.of(selection("SLOT-05", 0, 4.0d)), Set.of()));

        int purged = store.purgeExpired(clock, Duration.ofDays(30));

        assertThat(purged).isEqualTo(1);
        assertThat(store.findByRunId("run-stale")).isEmpty();
        assertThat(store.findByRunId("run-fresh")).isPresent();
    }

    @Test
    void resavingIdenticalRecordIsIdempotentButDifferentContentIsRejected() {
        RetrievalRunRecord record = run("run-idem", RUN_TIME,
                List.of(selection("SLOT-02", 0, 2.5d)), Set.of());
        store.save(record);
        store.save(record);

        assertThat(store.findSelectionsByRunId("run-idem")).hasSize(1);

        RetrievalRunRecord conflicting = run("run-idem", RUN_TIME,
                List.of(selection("SLOT-02", 0, 4.0d)), Set.of());
        assertThatThrownBy(() -> store.save(conflicting))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("append-only");
        assertThat(store.findSelectionsByRunId("run-idem"))
                .extracting(RetrievalSelection::effectiveWeight)
                .containsExactly(2.5d);
    }

    @Test
    void invalidSelectionsCannotBeConstructed() {
        assertThatThrownBy(() -> selection("ENT-001", 0, 1.0d))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("slotId must match");
        assertThatThrownBy(() -> selection("SLOT-01", -1, 1.0d))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rankPosition");
        assertThatThrownBy(() -> selection("SLOT-01", 0, Double.NaN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("finite");
        assertThatThrownBy(() -> new RetrievalRunRecord("run-x", RUN_TIME, TIE_BREAK,
                List.of(selection("SLOT-01", 0, 1.0d)), Set.of("SLOT-01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("both selected and failed");
    }

    private static RetrievalRunRecord run(String runId,
                                          Instant createdAt,
                                          List<RetrievalSelection> selections,
                                          Set<String> failedSlotIds) {
        return new RetrievalRunRecord(runId, createdAt, TIE_BREAK, selections, failedSlotIds);
    }

    private static RetrievalSelection selection(String slotId, int rankPosition, double effectiveWeight) {
        return new RetrievalSelection(slotId, rankPosition, effectiveWeight);
    }
}
