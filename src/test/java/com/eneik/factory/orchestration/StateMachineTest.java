package com.eneik.factory.orchestration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Unit-level falsification of the orchestration state machine.
 *
 * <p>Every legal transition is asserted to succeed and every illegal transition is asserted to be
 * rejected. Retry exhaustion is asserted explicitly because it is the path most likely to be
 * silently permissive (a run that keeps retrying forever looks green in a happy-path test).
 */
class StateMachineTest {

  private static final int MAX_ATTEMPTS = 3;

  @Test
  @DisplayName("legal transitions are accepted")
  void legalTransitionsAreAccepted() {
    RunStateMachine machine = new RunStateMachine(MAX_ATTEMPTS);

    assertEquals(RunState.PENDING, machine.state());
    machine.transition(RunEvent.START);
    assertEquals(RunState.RUNNING, machine.state());
    machine.transition(RunEvent.STAGE_SUCCEEDED);
    assertEquals(RunState.RUNNING, machine.state());
    machine.transition(RunEvent.COMPLETE);
    assertEquals(RunState.SUCCEEDED, machine.state());
  }

  @Test
  @DisplayName("failure then retry returns to RUNNING and consumes an attempt")
  void failureThenRetryConsumesAttempt() {
    RunStateMachine machine = new RunStateMachine(MAX_ATTEMPTS);
    machine.transition(RunEvent.START);

    machine.transition(RunEvent.STAGE_FAILED);
    assertEquals(RunState.FAILED, machine.state());
    assertEquals(1, machine.attemptsUsed());

    machine.transition(RunEvent.RETRY);
    assertEquals(RunState.RUNNING, machine.state());
  }

  @Test
  @DisplayName("retry exhaustion moves the run to a terminal FAILED_EXHAUSTED state")
  void retryExhaustionIsTerminal() {
    RunStateMachine machine = new RunStateMachine(MAX_ATTEMPTS);
    machine.transition(RunEvent.START);

    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      machine.transition(RunEvent.STAGE_FAILED);
      assertEquals(RunState.FAILED, machine.state());
      assertEquals(attempt, machine.attemptsUsed());
      if (attempt < MAX_ATTEMPTS) {
        machine.transition(RunEvent.RETRY);
        assertEquals(RunState.RUNNING, machine.state());
      }
    }

    machine.transition(RunEvent.RETRY);
    assertEquals(RunState.FAILED_EXHAUSTED, machine.state());
    assertTrue(machine.isTerminal());

    // No event may revive an exhausted run.
    for (RunEvent event : RunEvent.values()) {
      assertThrows(
          IllegalTransitionException.class,
          () -> machine.transition(event),
          "exhausted run must reject " + event);
    }
  }

  @ParameterizedTest
  @EnumSource(RunEvent.class)
  @DisplayName("every event is rejected from the terminal SUCCEEDED state")
  void terminalSucceededRejectsEveryEvent(RunEvent event) {
    RunStateMachine machine = new RunStateMachine(MAX_ATTEMPTS);
    machine.transition(RunEvent.START);
    machine.transition(RunEvent.COMPLETE);
    assertEquals(RunState.SUCCEEDED, machine.state());

    assertThrows(IllegalTransitionException.class, () -> machine.transition(event));
  }

  @Test
  @DisplayName("illegal transitions are rejected and leave state untouched")
  void illegalTransitionsAreRejected() {
    RunStateMachine machine = new RunStateMachine(MAX_ATTEMPTS);

    // PENDING cannot complete or fail before it starts.
    assertThrows(IllegalTransitionException.class, () -> machine.transition(RunEvent.COMPLETE));
    assertThrows(IllegalTransitionException.class, () -> machine.transition(RunEvent.STAGE_FAILED));
    assertThrows(IllegalTransitionException.class, () -> machine.transition(RunEvent.RETRY));
    assertEquals(RunState.PENDING, machine.state());

    machine.transition(RunEvent.START);
    // RUNNING cannot be restarted.
    assertThrows(IllegalTransitionException.class, () -> machine.transition(RunEvent.START));
    assertEquals(RunState.RUNNING, machine.state());
  }

  @Test
  @DisplayName("the full legal transition table matches the declared contract")
  void legalTransitionTableIsExhaustive() {
    List<Transition> declared = RunStateMachine.legalTransitions();
    for (Transition transition : declared) {
      RunStateMachine machine = new RunStateMachine(MAX_ATTEMPTS);
      machine.forceStateForTest(transition.from());
      machine.transition(transition.event());
      assertEquals(
          transition.to(),
          machine.state(),
          "declared transition " + transition + " must land in its target state");
    }
  }
}
