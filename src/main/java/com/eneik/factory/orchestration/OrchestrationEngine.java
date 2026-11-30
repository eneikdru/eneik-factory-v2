package com.eneik.factory.orchestration;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Executes a run's stages under bounded retries.
 *
 * <p>Each stage is attempted up to its {@code maxAttempts}. A stage that fails twice and
 * then succeeds within policy continues the run and records both failed attempts. A stage
 * that exhausts its retry budget fails the run with a reason naming the stage and attempt
 * count.</p>
 */
public final class OrchestrationEngine {

    /**
     * Executes the run. The {@code stageOutcome} predicate decides whether a single attempt
     * succeeds; it is supplied by the caller so the engine itself is deterministic.
     */
    public void execute(Run run, Predicate<Stage> stageOutcome) {
        Objects.requireNonNull(run, "run");
        Objects.requireNonNull(stageOutcome, "stageOutcome");
        run.start();
        for (Stage stage : run.getStages()) {
            boolean terminal = false;
            while (!terminal) {
                boolean succeeded = stageOutcome.test(stage);
                terminal = stage.recordAttempt(succeeded, succeeded ? null : "attempt failed");
            }
            if (stage.getStatus() == StageStatus.FAILED) {
                run.fail("stage '" + stage.getName() + "' exhausted retry budget after "
                        + stage.getAttemptCount() + " attempt(s)");
                return;
            }
        }
        run.complete();
    }

    /**
     * Selects the next candidate work item using the shared effective_weight function.
     */
    public Optional<Candidate> selectNext(List<Candidate> candidates) {
        return CandidateSelector.selectNext(candidates);
    }
}
