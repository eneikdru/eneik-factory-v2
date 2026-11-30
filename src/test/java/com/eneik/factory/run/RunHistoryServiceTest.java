package com.eneik.factory.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

@DataJpaTest
@Import(RunHistoryService.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate"
})
class RunHistoryServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T22:34:31Z");

    @Autowired
    private RunRepository runRepository;

    @Autowired
    private StageTransitionRepository transitionRepository;

    private RunHistoryService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        service = new RunHistoryService(runRepository, transitionRepository, fixedClock);
    }

    @Test
    void recordsTransitionWithRunStageOutcomeAndDuration() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        assertThat(service.beginRun(runId)).isTrue();

        assertThat(service.recordStageCompletion(
                runId, "build", StageOutcome.SUCCEEDED, Duration.ofMillis(1234))).isTrue();

        var history = transitionRepository.findByRunIdOrderBySequenceNumberAsc(runId);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getRunId()).isEqualTo(runId);
        assertThat(history.get(0).getStage()).isEqualTo("build");
        assertThat(history.get(0).getOutcome()).isEqualTo(StageOutcome.SUCCEEDED);
        assertThat(history.get(0).getDurationMillis()).isEqualTo(1234L);
    }

    @Test
    void resumesFromLastSuccessfulStage() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        service.beginRun(runId);
        service.recordStageCompletion(runId, "build", StageOutcome.SUCCEEDED, Duration.ofMillis(10));
        service.recordStageCompletion(runId, "test", StageOutcome.SUCCEEDED, Duration.ofMillis(20));

        assertThat(service.resumeStage(runId)).contains("test");
    }

    @Test
    void compareAndSwapPreventsLostUpdate() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        service.beginRun(runId);

        Instant now = FIXED_NOW;
        int first = runRepository.compareAndSwapStatus(
                runId, RunStatus.RUNNING, RunStatus.COMPLETED, "done", now);
        int second = runRepository.compareAndSwapStatus(
                runId, RunStatus.RUNNING, RunStatus.FAILED, "late", now);

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        assertThat(runRepository.findById(runId).orElseThrow().getStatus())
                .isEqualTo(RunStatus.COMPLETED);
    }

    @Test
    void marksRunStalledWhenHeartbeatExceedsTimeout() {
        UUID runId = UUID.randomUUID();
        service.startRun(runId);
        service.beginRun(runId);

        var run = runRepository.findById(runId).orElseThrow();
        run.setStallTimeoutSeconds(60);
        runRepository.saveAndFlush(run);

        var stalled = service.detectStalls();

        assertThat(stalled).contains(runId);
        var reloaded = runRepository.findById(runId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(RunStatus.STALLED);
        assertThat(reloaded.getFailureReason()).contains("stall");
    }
}
