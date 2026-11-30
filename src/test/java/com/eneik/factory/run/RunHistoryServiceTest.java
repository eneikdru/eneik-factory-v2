package com.eneik.factory.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
@Import({RunHistoryService.class, ClockConfig.class})
class RunHistoryServiceTest {

    private static final Instant FIXED = Instant.parse("2026-11-29T22:34:31Z");

    @Autowired
    private RunHistoryService service;

    @Autowired
    private RunRepository runs;

    @Autowired
    private StageTransitionRepository transitions;

    @BeforeEach
    void reset() {
        transitions.deleteAll();
        runs.deleteAll();
    }

    @Test
    void recordsTransitionWithRunStageOutcomeAndDuration() {
        service.startRun("run-1");

        StageTransition t = service.recordStage("run-1", "build", StageOutcome.SUCCEEDED, 1234L);

        assertThat(t.getRunId()).isEqualTo("run-1");
        assertThat(t.getStage()).isEqualTo("build");
        assertThat(t.getOutcome()).isEqualTo(StageOutcome.SUCCEEDED);
        assertThat(t.getDurationMs()).isEqualTo(1234L);
        assertThat(service.history("run-1")).hasSize(1);
    }

    @Test
    void resumesFromLastSuccessfulStageAfterCrash() {
        service.startRun("run-2");
        service.recordStage("run-2", "build", StageOutcome.SUCCEEDED, 10L);
        service.recordStage("run-2", "test", StageOutcome.SUCCEEDED, 20L);
        service.recordStage("run-2", "deploy", StageOutcome.FAILED, 30L);

        assertThat(service.lastSuccessfulStage("run-2")).contains("test");
        assertThat(service.isStageCompleted("run-2", "build")).isTrue();
        assertThat(service.isStageCompleted("run-2", "deploy")).isFalse();
    }

    @Test
    void completedStageCannotBeRecordedTwice() {
        service.startRun("run-3");
        service.recordStage("run-3", "build", StageOutcome.SUCCEEDED, 10L);

        assertThatThrownBy(() -> service.recordStage("run-3", "build", StageOutcome.SUCCEEDED, 10L))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(service.history("run-3")).hasSize(1);
    }

    @Test
    void terminalRunRejectsFurtherTransitions() {
        service.startRun("run-4");
        assertThat(service.completeRun("run-4")).isTrue();

        assertThatThrownBy(() -> service.recordStage("run-4", "late", StageOutcome.SUCCEEDED, 1L))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.completeRun("run-4")).isFalse();
    }

    @Test
    void stallDetectorFailsRunWithoutHeartbeat() {
        service.startRun("run-5");

        List<String> failed = service.detectStalled(Duration.ofSeconds(60));

        assertThat(failed).containsExactly("run-5");
        Run reloaded = runs.findById("run-5").orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(RunStatus.FAILED);
        assertThat(reloaded.getFailureReason()).contains("stalled");
    }

    @Test
    void freshHeartbeatIsNotStalled() {
        service.startRun("run-6");
        service.recordStage("run-6", "build", StageOutcome.SUCCEEDED, 5L);

        assertThat(service.detectStalled(Duration.ofHours(1))).isEmpty();
        assertThat(runs.findById("run-6").orElseThrow().getStatus()).isEqualTo(RunStatus.RUNNING);
    }

    @Test
    void compareAndSwapPreventsLostUpdate() {
        service.startRun("run-7");

        int first = runs.advanceStage("run-7", "build", FIXED);
        int second = runs.advanceStage("run-7", "build", FIXED);

        assertThat(first).isEqualTo(1);
        assertThat(second).isEqualTo(1);
        assertThat(runs.findById("run-7").orElseThrow().getCurrentStage()).isEqualTo("build");

        assertThat(service.completeRun("run-7")).isTrue();
        assertThat(runs.advanceStage("run-7", "deploy", FIXED)).isZero();
        assertThat(runs.findById("run-7").orElseThrow().getCurrentStage()).isEqualTo("build");
    }

    @Test
    void clockIsInjectableAndDeterministic() {
        Clock fixed = Clock.fixed(FIXED, ZoneOffset.UTC);
        RunHistoryService deterministic = new RunHistoryService(runs, transitions, fixed);

        Run run = deterministic.startRun("run-8");

        assertThat(run.getCreatedAt()).isEqualTo(FIXED);
        assertThat(run.getLastHeartbeat()).isEqualTo(FIXED);
    }
}
