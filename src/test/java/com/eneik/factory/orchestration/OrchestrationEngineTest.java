package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OrchestrationEngineTest {

    @Test
    void stageThatFailsTwiceThenSucceedsContinuesAndRecordsBothAttempts() {
        InMemoryRunRepository repo = new InMemoryRunRepository();
        repo.create("run-1", RunState.PENDING);
        OrchestrationEngine engine = new OrchestrationEngine(repo, 3);

        AtomicInteger calls = new AtomicInteger();
        StageExecutor executor = (stage, attempt) -> {
            int n = calls.incrementAndGet();
            return n < 3 ? StageOutcome.failure("transient") : StageOutcome.success();
        };

        RunResult result = engine.run("run-1", List.of("build"), executor);

        assertTrue(result.succeeded());
        assertEquals(RunState.SUCCEEDED, repo.findState("run-1").orElseThrow());
        List<StageAttempt> attempts = repo.attemptsFor("run-1");
        assertEquals(3, attempts.size());
        assertFalse(attempts.get(0).succeeded());
        assertFalse(attempts.get(1).succeeded());
        assertTrue(attempts.get(2).succeeded());
    }

    @Test
    void exhaustedRetryBudgetFailsRunWithStageAndAttemptCount() {
        InMemoryRunRepository repo = new InMemoryRunRepository();
        repo.create("run-2", RunState.PENDING);
        OrchestrationEngine engine = new OrchestrationEngine(repo, 2);

        StageExecutor executor = (stage, attempt) -> StageOutcome.failure("boom");

        RunResult result = engine.run("run-2", List.of("deploy"), executor);

        assertFalse(result.succeeded());
        assertEquals(RunState.FAILED, repo.findState("run-2").orElseThrow());
        assertTrue(result.failureReason().contains("deploy"));
        assertTrue(result.failureReason().contains("2 attempt"));
        assertEquals(2, repo.attemptsFor("run-2").size());
    }

    @Test
    void illegalTransitionIsRejectedWithTypedErrorAndNoStatePersisted() {
        InMemoryRunRepository repo = new InMemoryRunRepository();
        repo.create("run-3", RunState.SUCCEEDED);
        OrchestrationEngine engine = new OrchestrationEngine(repo, 1);

        StageExecutor executor = (stage, attempt) -> StageOutcome.success();

        assertThrows(IllegalTransitionException.class,
                () -> engine.run("run-3", List.of("build"), executor));
        assertEquals(RunState.SUCCEEDED, repo.findState("run-3").orElseThrow());
        assertTrue(repo.attemptsFor("run-3").isEmpty());
    }

    @Test
    void terminalStatesAreAbsorbing() {
        assertFalse(RunState.SUCCEEDED.canTransitionTo(RunState.RUNNING));
        assertFalse(RunState.FAILED.canTransitionTo(RunState.RUNNING));
        assertTrue(RunState.PENDING.canTransitionTo(RunState.RUNNING));
        assertTrue(RunState.RUNNING.canTransitionTo(RunState.FAILED));
    }
}
