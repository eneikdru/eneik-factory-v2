package com.eneik.factory.orchestration;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Executes a stage under its bounded retry budget, recording every attempt.
 *
 * <p>Clock and id supplier are injected so tests are reproducible.</p>
 */
public final class StageRunner {

    private final Clock clock;
    private final Supplier<String> idSupplier;

    public StageRunner(Clock clock, Supplier<String> idSupplier) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.idSupplier = Objects.requireNonNull(idSupplier, "idSupplier");
    }

    public static StageRunner withRandomIds(Clock clock) {
        return new StageRunner(clock, () -> UUID.randomUUID().toString());
    }

    /**
     * Runs the stage, retrying on failure until success or budget exhaustion.
     *
     * @param stage the stage execution
     * @param action the stage action; returns true on success, false on failure
     * @return true when the stage succeeded
     */
    public boolean run(StageExecution stage, Supplier<Boolean> action) {
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(action, "action");
        stage.start();
        while (!stage.isRetryBudgetExhausted()) {
            boolean ok;
            try {
                ok = Boolean.TRUE.equals(action.get());
            } catch (RuntimeException e) {
                ok = false;
            }
            Instant now = clock.instant();
            StageAttempt attempt = new StageAttempt(
                    idSupplier.get(),
                    stage.getAttemptCount() + 1,
                    ok ? AttemptOutcome.SUCCEEDED : AttemptOutcome.FAILED,
                    ok ? null : "attempt failed",
                    now);
            if (stage.recordAttempt(attempt)) {
                return true;
            }
        }
        return false;
    }
}
