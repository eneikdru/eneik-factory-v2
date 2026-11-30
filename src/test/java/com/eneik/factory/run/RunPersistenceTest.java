package com.eneik.factory.run;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class RunPersistenceTest {

    @Autowired
    private RunRepository runRepository;

    @Autowired
    private StageTransitionRepository transitionRepository;

    @Test
    void transitionRecordStoresRunStageOutcomeAndDuration() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID runId = UUID.randomUUID();
        runRepository.save(new RunEntity(runId, now));

        transitionRepository.save(new StageTransitionEntity(
                UUID.randomUUID(), runId, 1L, "build", StageOutcome.SUCCESS, 1234L, now));

        List<StageTransitionEntity> history =
                transitionRepository.findByRunIdOrderBySequenceAsc(runId);
        assertThat(history).hasSize(1);
        StageTransitionEntity record = history.get(0);
        assertThat(record.getRunId()).isEqualTo(runId);
        assertThat(record.getStage()).isEqualTo("build");
        assertThat(record.getOutcome()).isEqualTo(StageOutcome.SUCCESS);
        assertThat(record.getDurationMillis()).isEqualTo(1234L);
    }

    @Test
    void resumeReadsLastSuccessfulStage() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID runId = UUID.randomUUID();
        runRepository.save(new RunEntity(runId, now));

        transitionRepository.save(new StageTransitionEntity(
                UUID.randomUUID(), runId, 1L, "build", StageOutcome.SUCCESS, 10L, now));
        transitionRepository.save(new StageTransitionEntity(
                UUID.randomUUID(), runId, 2L, "test", StageOutcome.FAILURE, 20L, now));

        StageTransitionEntity lastSuccess = transitionRepository
                .findFirstByRunIdAndOutcomeOrderBySequenceDesc(runId, StageOutcome.SUCCESS)
                .orElseThrow();
        assertThat(lastSuccess.getStage()).isEqualTo("build");
        assertThat(lastSuccess.getSequence()).isEqualTo(1L);
    }

    @Test
    void compareAndSetStatusPreventsLostUpdate() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID runId = UUID.randomUUID();
        runRepository.save(new RunEntity(runId, now));

        int first = runRepository.compareAndSetStatus(
                runId, RunStatus.RUNNING, RunStatus.COMPLETED, now);
        int second = runRepository.compareAndSetStatus(
                runId, RunStatus.RUNNING, RunStatus.FAILED, now);

        assertThat(first).isEqualTo(1);
        assertThat(second).isZero();
        assertThat(runRepository.findById(runId).orElseThrow().getStatus())
                .isEqualTo(RunStatus.COMPLETED);
    }

    @Test
    void stalledRunIsDetectedByHeartbeatCutoff() {
        Instant old = Instant.parse("2026-01-01T00:00:00Z");
        Instant cutoff = Instant.parse("2026-01-01T01:00:00Z");
        UUID runId = UUID.randomUUID();
        runRepository.save(new RunEntity(runId, old));

        List<RunEntity> stalled = runRepository.findStalled(RunStatus.RUNNING, cutoff);
        assertThat(stalled).extracting(RunEntity::getId).containsExactly(runId);
    }
}
