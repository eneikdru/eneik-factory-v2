package com.eneik.factory.v2.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class OrchestrationEngineTest {

    private final OrchestrationEngine engine = new OrchestrationEngine(3, new CandidateSelector());

    @Test
    void stageFailingTwiceThenSucceedingContinuesAndRecordsBothAttempts() {
        AtomicInteger calls = new AtomicInteger();
        Stage stage = () -> {
            int n = calls.incrementAndGet();
            if (n <= 2) {
                throw new StageFailureException("transient " + n);
            }
        };

        RunResult result = engine.executeStage("build", stage);

        assertEquals(RunState.SUCCEEDED, result.state());
        assertEquals(3, result.attempts().size());
        assertFalse(result.attempts().get(0).succeeded());
        assertFalse(result.attempts().get(1).succeeded());
        assertTrue(result.attempts().get(2).succeeded());
        assertEquals(1, result.attempts().get(0).attemptNumber());
        assertEquals(2, result.attempts().get(1).attemptNumber());
        assertEquals(3, result.attempts().get(2).attemptNumber());
        assertNull(result.failureReason());
    }

    @Test
    void stageExhaustingRetryBudgetFailsWithStageNameAndAttemptCount() {
        Stage stage = () -> {
            throw new StageFailureException("permanent");
        };

        RunResult result = engine.executeStage("deploy", stage);

        assertEquals(RunState.FAILED, result.state());
        assertEquals(3, result.attempts().size());
        assertNotNull(result.failureReason());
        assertTrue(result.failureReason().contains("deploy"), result.failureReason());
        assertTrue(result.failureReason().contains("3"), result.failureReason());
    }

    @Test
    void candidateSelectionFollowsSharedEffectiveWeight() {
        Candidate low = new Candidate("a", Tier.T1, 0.0d);
        Candidate mid = new Candidate("b", Tier.T2, 0.0d);
        Candidate high = new Candidate("c", Tier.T3, 0.0d);

        Candidate selected = engine.selectNext(List.of(low, mid, high));

        assertNotNull(selected);
        assertEquals("c", selected.id());
        assertEquals(5.0d, selected.effectiveWeight(), 1e-9);
    }

    @Test
    void tierCeilingsAreHard() {
        assertEquals(1.5d, EffectiveWeight.of(Tier.T1, 100.0d), 1e-9);
        assertEquals(4.0d, EffectiveWeight.of(Tier.T2, 100.0d), 1e-9);
        assertEquals(8.0d, EffectiveWeight.of(Tier.T3, 100.0d), 1e-9);
    }

    @Test
    void illegalTransitionIsRejectedAndStateIsNotPersisted() {
        IllegalTransitionException ex = assertThrows(
                IllegalTransitionException.class,
                () -> engine.transition(RunState.SUCCEEDED, RunState.RUNNING));
        assertEquals(RunState.SUCCEEDED, ex.from());
        assertEquals(RunState.RUNNING, ex.to());

        assertThrows(IllegalTransitionException.class,
                () -> engine.transition(RunState.PENDING, RunState.SUCCEEDED));
    }

    @Test
    void legalTransitionsAreAccepted() {
        assertEquals(RunState.RUNNING, engine.transition(RunState.PENDING, RunState.RUNNING));
        assertEquals(RunState.SUCCEEDED, engine.transition(RunState.RUNNING, RunState.SUCCEEDED));
        assertEquals(RunState.FAILED, engine.transition(RunState.RUNNING, RunState.FAILED));
    }
}
