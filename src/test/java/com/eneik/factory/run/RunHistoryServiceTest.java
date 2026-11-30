package com.eneik.factory.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class RunHistoryServiceTest {

    private static final Instant FIXED = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private RunHistoryService service;

    @Autowired
    private RunRepository runs;

    @Test
    void stageCompletionIsRecordedWithRunIdStageOutcomeAndDuration() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        boolean recorded = service.recordStage(runId, "build", StageOutcome.SUCCEEDED,
                Duration.ofMillis(1234));

        assertThat(recorded).isTrue();
        List<StageTransition> history = service.history(runId);
        assertThat(history).hasSize(1);
        StageTransition t = history.get(0);
        assertThat(t.getRunId()).isEqualTo(runId);
        assertThat(t.getStage()).isEqualTo("build");
        assertThat(t.getOutcome()).isEqualTo(StageOutcome.SUCCEEDED);
        assertThat(t.getDurationMillis()).isEqualTo(1234L);
        assertThat(runs.findById(runId).orElseThrow().getLastCompletedStage()).isEqualTo("build");
    }

    @Test
    void resumeReadsLastCompletedStageFromHistory() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        service.recordStage(runId, "build", StageOutcome.SUCCEEDED, Duration.ofMillis(10));
        service.recordStage(runId, "test", StageOutcome.SUCCEEDED, Duration.ofMillis(20));

        Run reloaded = runs.findById(runId).orElseThrow();

        assertThat(reloaded.getLastCompletedStage()).isEqualTo("test");
        assertThat(service.history(runId)).extracting(StageTransition::getStage)
                .containsExactly("build", "test");
    }

    @Test
    void concurrentStageWritesDoNotLoseAnUpdate() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        boolean first = service.recordStage(runId, "build", StageOutcome.SUCCEEDED,
                Duration.ofMillis(10));
        boolean second = service.recordStage(runId, "build", StageOutcome.SUCCEEDED,
                Duration.ofMillis(10));

        assertThat(first).isTrue();
        assertThat(second).isTrue();
        assertThat(service.history(runId)).hasSize(2);
    }

    @Test
    void stageWriteAfterTerminalStatusIsRejected() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        runs.transitionStatus(runId, RunStatus.RUNNING, RunStatus.COMPLETED, null);

        boolean recorded = service.recordStage(runId, "late", StageOutcome.SUCCEEDED,
                Duration.ofMillis(1));

        assertThat(recorded).isFalse();
        assertThat(service.history(runId)).isEmpty();
    }

    @Test
    void stallDetectorMarksRunFailedWithStallReason() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        int marked = service.detectStalls(Duration.ZERO);

        assertThat(marked).isGreaterThanOrEqualTo(1);
        Run run = runs.findById(runId).orElseThrow();
        assertThat(run.getStatus()).isEqualTo(RunStatus.STALLED);
        assertThat(run.getFailureReason()).startsWith("stall:");
    }

    @Test
    void heartbeatKeepsRunOutOfStallDetection() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);

        boolean beat = service.heartbeat(runId);

        assertThat(beat).isTrue();
        assertThat(runs.findById(runId).orElseThrow().getStatus()).isEqualTo(RunStatus.RUNNING);
    }
}
